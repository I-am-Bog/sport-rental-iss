package com.sportrental.exception;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.method.annotation.MethodArgumentConversionNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.view.RedirectView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Перехватывает исключения всех контроллеров и вместо технической страницы с трассировкой
 * показывает шаблон с понятным сообщением и нужным кодом ответа.
 *
 * <p>Тексты внутренних исключений пользователю не передаются: на странице 500 написано
 * только то, что произошло, а подробности остаются в журнале сервера.</p>
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Создает обработчик ошибок; настройки не требуются, тексты сообщений заданы в методах. */
    public GlobalExceptionHandler() {
    }

    /**
     * Запись не найдена.
     *
     * @param ex исключение с текстом, какой записи не хватает
     * @return страница 404 с текстом исключения
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ModelAndView notFound(ResourceNotFoundException ex) {
        return page("error/404", HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * Адрес не существует, содержит неверный номер записи в пути или не принимает такой запрос.
     *
     * @param request запрос, адрес которого попадает в сообщение
     * @return страница 404 с адресом запроса
     */
    @ExceptionHandler({NoHandlerFoundException.class,
            NoResourceFoundException.class,
            MissingPathVariableException.class,
            HttpRequestMethodNotSupportedException.class,
            HttpMediaTypeNotSupportedException.class})
    public ModelAndView unknownAddress(HttpServletRequest request) {
        return page("error/404", HttpStatus.NOT_FOUND,
                "Страница по адресу " + safePath(request) + " не найдена.");
    }

    /**
     * Параметр адреса не удалось прочитать, например номер страницы или записи задан текстом.
     * Неверный номер в пути адреса означает, что такой страницы нет, поэтому ответ 404;
     * неверный параметр запроса после знака вопроса — ошибка в самом запросе, ответ 400.
     *
     * @param ex исключение преобразования параметра; по нему определяется, задан ли параметр в пути
     * @param request запрос с адресом, который попадает в сообщение
     * @return страница 404, если неверен номер в пути, иначе страница 400
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,
            MethodArgumentConversionNotSupportedException.class,
            MissingRequestValueException.class})
    public ModelAndView wrongParameter(Exception ex, HttpServletRequest request) {
        if (ex instanceof MethodArgumentTypeMismatchException mismatch
                && mismatch.getParameter() != null
                && mismatch.getParameter().hasParameterAnnotation(PathVariable.class)) {
            return unknownAddress(request);
        }
        return page("error/400", HttpStatus.BAD_REQUEST,
                "В адресе страницы есть параметр, который не удалось прочитать: " + safePath(request)
                        + ". Откройте страницу заново из меню.");
    }

    /**
     * Действие запрещено правилом предметной области, текст исключения готов для показа.
     *
     * @param ex исключение предметной области, его текст показывается пользователю
     * @return страница 400 с текстом исключения
     */
    @ExceptionHandler({OperationNotAllowedException.class, ItemNotAvailableException.class})
    public ModelAndView notAllowed(RuntimeException ex) {
        return page("error/400", HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /**
     * Запрос не удалось прочитать либо база отклонила запись из-за ограничений целостности.
     *
     * @param ex исключение чтения запроса или нарушения целостности; текст не показывается
     * @return страница 400 с общим пояснением
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, DataIntegrityViolationException.class})
    public ModelAndView badRequest(Exception ex) {
        return page("error/400", HttpStatus.BAD_REQUEST,
                "Запрос не обработан: данные не прошли проверку или противоречат уже сохраненным записям.");
    }

    /**
     * Пользователь вошел, но его роль не позволяет открыть страницу или выполнить действие.
     *
     * @return страница 403 с пояснением, что роль не дает доступа
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ModelAndView accessDenied() {
        return page("error/403", HttpStatus.FORBIDDEN,
                "У вашей роли нет доступа к этой странице или действию.");
    }

    /**
     * Загруженный файл (фото инвентаря) больше транспортного предела или не удалось прочитать.
     * Такой запрос не разбирается и до контроллера не доходит; пользователь возвращается в ту же
     * форму с сообщением. CSRF-поле из неразобранного запроса тоже не читается, поэтому запрос
     * может прийти сюда через forward со страницы 403 — адрес формы тогда берется из атрибута
     * forward, а не из текущего адреса. Текст сообщения форма выбирает по коду в адресе
     * (photoError=size или unreadable).
     *
     * @param ex исключение загрузки: превышен размер файла либо запрос не разобран
     * @param request запрос или его атрибут forward, из которого берется адрес формы
     * @return перенаправление назад в форму с кодом ошибки в адресе
     */
    @ExceptionHandler(MultipartException.class)
    public ModelAndView photoNotUploaded(MultipartException ex, HttpServletRequest request) {
        Object forwardedFrom = request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
        String uri = forwardedFrom != null ? forwardedFrom.toString() : request.getRequestURI();
        String back = uri != null && uri.matches(".*/inventory/\\d+/edit") ? uri : "/inventory/new";
        String code = ex instanceof MaxUploadSizeExceededException ? "size" : "unreadable";
        log.warn("Файл фото не загружен ({}), запрос {}", code, safePath(request));
        RedirectView view = new RedirectView(back + "?photoError=" + code, true, false, false);
        return new ModelAndView(view);
    }

    /**
     * Все прочие ошибки: приложение продолжает работать, подробности пишутся в журнал.
     *
     * @param ex непредвиденное исключение; записывается в журнал
     * @param request запрос, адрес которого попадает в журнал
     * @return страница 500 с общим текстом без внутренних подробностей
     */
    @ExceptionHandler(Exception.class)
    public ModelAndView unexpected(Exception ex, HttpServletRequest request) {
        log.error("Необработанная ошибка при запросе {}", safePath(request), ex);
        return page("error/500", HttpStatus.INTERNAL_SERVER_ERROR,
                "Внутренняя ошибка сервера. Данные не изменены. Обновите страницу или вернитесь на главную.");
    }

    /**
     * Собирает страницу ошибки из шаблона: в модель добавляются код состояния и текст сообщения, а ответу задается
     * нужный код.
     *
     * @param view имя шаблона страницы ошибки, например error/404
     * @param status код состояния ответа
     * @param message текст сообщения, который показывается на странице
     * @return модель и вид, которые отдают страницу ошибки
     */
    private ModelAndView page(String view, HttpStatus status, String message) {
        ModelAndView modelAndView = new ModelAndView(view);
        modelAndView.setStatus(status);
        modelAndView.addObject("status", status.value());
        modelAndView.addObject("message", message);
        return modelAndView;
    }

    /**
     * Адрес запроса с параметрами для сообщения об ошибке; длинный адрес обрезается.
     *
     * @param request запрос, адрес и строка параметров которого попадают в сообщение
     * @return адрес запроса с параметрами, обрезанный до 160 символов, без переносов строк; «(адрес не определен)»,
     *          если адрес запроса не задан
     */
    private String safePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String query = request.getQueryString();
        String path = uri == null ? "(адрес не определен)"
                : uri + (query == null || query.isBlank() ? "" : "?" + query);
        if (path.length() > 160) {
            path = path.substring(0, 160) + "…";
        }
        return path.replace("\n", "").replace("\r", "");
    }

}
