package com.sportrental.exception;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.MethodArgumentConversionNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Проверка страниц ошибок: каждая ошибка получает свой код ответа и понятный текст,
 * а технические подробности пользователю не показываются.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    /** Метод контроллера с параметрами разных видов, чтобы построить MethodParameter. */
    @SuppressWarnings("unused")
    private static class Controller {
        /**
         * Метод-образец контроллера с параметрами двух видов: номер записи в пути и номер страницы в строке запроса.
         * Тела не имеет и нужен только чтобы построить для его параметров описания вида MethodParameter.
         *
         * @param id номер записи в пути адреса
         * @param page номер страницы в строке запроса
         */
        void open(@PathVariable("id") Long id, @RequestParam("page") int page) {
        }
    }

    /**
     * Строит описание параметра метода-образца open: по индексу выбирается параметр id или page.
     *
     * @param index индекс параметра в сигнатуре метода open: 0 для номера в пути, 1 для номера страницы
     * @return описание параметра метода open
     */
    private static MethodParameter parameter(int index) {
        try {
            Method method = Controller.class.getDeclaredMethod("open", Long.class, int.class);
            return new MethodParameter(method, index);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("тестовый метод контроллера не найден", ex);
        }
    }

    /**
     * Проверяет страницу ошибки: шаблон, код ответа, тот же код числом в модели и текст сообщения.
     *
     * @param view модель и представление, которые вернул обработчик
     * @param template ожидаемый шаблон страницы ошибки, например error/404
     * @param status ожидаемый код ответа
     * @param message ожидаемый текст сообщения в модели
     */
    private static void assertPage(ModelAndView view, String template, HttpStatus status, String message) {
        assertEquals(template, view.getViewName());
        assertEquals(status, view.getStatus());
        assertEquals(status.value(), view.getModel().get("status"));
        assertEquals(message, view.getModel().get("message"));
    }

    /**
     * Задает для запроса-заглушки адрес страницы и строку параметров после знака вопроса.
     *
     * @param uri адрес страницы, который вернет заглушка запроса
     * @param query строка параметров после знака вопроса или null, если параметров нет
     */
    private void addressed(String uri, String query) {
        when(request.getRequestURI()).thenReturn(uri);
        when(request.getQueryString()).thenReturn(query);
    }

    /** Группа тестов «запись или адрес не найдены». */
    @Nested
    @DisplayName("запись или адрес не найдены")
    class NotFound {

        /** Отсутствующая запись дает страницу 404 с текстом исключения. */
        @Test
        @DisplayName("отсутствующая запись дает страницу 404 с текстом исключения")
        void record() {
            assertPage(handler.notFound(new ResourceNotFoundException("Аренда не найдена")),
                    "error/404", HttpStatus.NOT_FOUND, "Аренда не найдена");
        }

        /** Неизвестный адрес или запрос, который страница не принимает, дают страницу 404. */
        @Test
        @DisplayName("неизвестный адрес или запрос, который страница не принимает, дают страницу 404")
        void address() {
            addressed("/rentals/abc", null);
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу /rentals/abc не найдена.");
        }

        /** В сообщении учитываются параметры адреса. */
        @Test
        @DisplayName("в сообщении учитываются параметры адреса")
        void withQuery() {
            addressed("/rentals", "status=ACTIVE&sort=start");
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу /rentals?status=ACTIVE&sort=start не найдена.");

            addressed("/rentals", "   ");
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу /rentals не найдена.");
        }

        /** Неизвестный адрес обозначается словами, а длинный обрезается до 160 символов. */
        @Test
        @DisplayName("неизвестный адрес обозначается словами, а длинный обрезается до 160 символов")
        void safePath() {
            addressed(null, null);
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу (адрес не определен) не найдена.");

            addressed("/" + "a".repeat(200), null);
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу /" + "a".repeat(159) + "… не найдена.");

            String fitting = "/" + "a".repeat(155);
            addressed(fitting, "x=1");
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу " + fitting + "?x=1 не найдена.");
        }

        /** Переводы строк из адреса в сообщение не попадают. */
        @Test
        @DisplayName("переводы строк из адреса в сообщение не попадают")
        void noLineBreaks() {
            addressed("/a\nb\r\nc", null);
            assertPage(handler.unknownAddress(request), "error/404", HttpStatus.NOT_FOUND,
                    "Страница по адресу /abc не найдена.");
        }
    }

    /** Группа тестов «неверный параметр запроса». */
    @Nested
    @DisplayName("неверный параметр запроса")
    class WrongParameter {

        /** Номер записи в пути не читается — такой страницы нет. */
        @Test
        @DisplayName("номер записи в пути не читается — такой страницы нет")
        void pathVariable() {
            addressed("/rentals/abc/edit", null);
            assertPage(handler.wrongParameter(new MethodArgumentTypeMismatchException(
                            "abc", Long.class, "id", parameter(0), new NumberFormatException("abc")), request),
                    "error/404", HttpStatus.NOT_FOUND, "Страница по адресу /rentals/abc/edit не найдена.");
        }

        /** Параметр после знака вопроса не читается — ошибка в запросе. */
        @Test
        @DisplayName("параметр после знака вопроса не читается — ошибка в запросе")
        void requestParameter() {
            addressed("/rentals", "page=abc");
            String message = "В адресе страницы есть параметр, который не удалось прочитать: /rentals?page=abc."
                    + " Откройте страницу заново из меню.";
            assertPage(handler.wrongParameter(new MethodArgumentTypeMismatchException(
                    "abc", int.class, "page", parameter(1), new NumberFormatException("abc")), request),
                    "error/400", HttpStatus.BAD_REQUEST, message);
            assertPage(handler.wrongParameter(new MethodArgumentConversionNotSupportedException(
                    "abc", int.class, "page", parameter(1), null), request),
                    "error/400", HttpStatus.BAD_REQUEST, message);
            assertPage(handler.wrongParameter(new MissingRequestHeaderException("X-Count", parameter(1), false),
                    request), "error/400", HttpStatus.BAD_REQUEST, message);
        }

        /** Без сведений о параметре — ошибка в запросе, а не потерянная страница. */
        @Test
        @DisplayName("без сведений о параметре — ошибка в запросе, а не потерянная страница")
        void unknownParameter() {
            addressed("/inventory", "size=xxl");
            assertPage(handler.wrongParameter(new MethodArgumentTypeMismatchException(
                            "xxl", Integer.class, "size", null, new NumberFormatException("xxl")), request),
                    "error/400", HttpStatus.BAD_REQUEST,
                    "В адресе страницы есть параметр, который не удалось прочитать: /inventory?size=xxl."
                            + " Откройте страницу заново из меню.");
        }
    }

    /** Группа тестов «отказ в действии и испорченный запрос». */
    @Nested
    @DisplayName("отказ в действии и испорченный запрос")
    class Refused {

        /** Нарушение правила предметной области показывается страницей 400. */
        @Test
        @DisplayName("нарушение правила предметной области показывается страницей 400")
        void notAllowed() {
            assertPage(handler.notAllowed(new OperationNotAllowedException("Нельзя удалить собственную учетную запись")),
                    "error/400", HttpStatus.BAD_REQUEST, "Нельзя удалить собственную учетную запись");
            assertPage(handler.notAllowed(new ItemNotAvailableException("«SKI-001» уже занята")),
                    "error/400", HttpStatus.BAD_REQUEST, "«SKI-001» уже занята");
        }

        /** Нечитаемый запрос и нарушение целостности объясняются без технических деталей. */
        @Test
        @DisplayName("нечитаемый запрос и нарушение целостности объясняются без технических деталей")
        void badRequest() {
            String message = "Запрос не обработан: данные не прошли проверку или противоречат уже сохраненным записям.";
            assertPage(handler.badRequest(new HttpMessageNotReadableException(
                            "JSON parse error", new ServletServerHttpRequest(new MockHttpServletRequest()))),
                    "error/400", HttpStatus.BAD_REQUEST, message);
            assertPage(handler.badRequest(new DataIntegrityViolationException(
                            "duplicate key value violates unique constraint \"uk_users_login\"")),
                    "error/400", HttpStatus.BAD_REQUEST, message);
        }

        /** Нехватка прав показывается страницей 403. */
        @Test
        @DisplayName("нехватка прав показывается страницей 403")
        void accessDenied() {
            assertPage(handler.accessDenied(), "error/403", HttpStatus.FORBIDDEN,
                    "У вашей роли нет доступа к этой странице или действию.");
        }
    }

    /** Группа тестов «файл фото не загрузился». */
    @Nested
    @DisplayName("файл фото не загрузился")
    class Photo {

        /**
         * Проверяет, что обработчик вернул перенаправление без кода ответа на заданный адрес.
         *
         * @param view модель и представление, которые вернул обработчик
         * @param expected ожидаемый адрес перенаправления
         */
        private void assertRedirect(ModelAndView view, String expected) {
            assertTrue(view.getView() instanceof RedirectView, "ожидается перенаправление");
            assertNull(view.getStatus());
            assertEquals(expected, ((RedirectView) view.getView()).getUrl());
        }

        /** Слишком большой файл возвращает в форму единицы с кодом size. */
        @Test
        @DisplayName("слишком большой файл возвращает в форму единицы с кодом size")
        void size() {
            addressed("/inventory", null);
            when(request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI)).thenReturn("/inventory/12/edit");
            assertRedirect(handler.photoNotUploaded(new MaxUploadSizeExceededException(9_437_184L), request),
                    "/inventory/12/edit?photoError=size");
        }

        /** Нечитаемый файл из новой единицы возвращает на ту же форму с кодом unreadable. */
        @Test
        @DisplayName("нечитаемый файл из новой единицы возвращает на ту же форму с кодом unreadable")
        void unreadable() {
            addressed("/inventory/new", null);
            assertRedirect(handler.photoNotUploaded(new MultipartException("Failed to parse multipart servlet request"),
                    request), "/inventory/new?photoError=unreadable");
        }

        /** Если адрес формы не опознан, возвращается на форму новой единицы. */
        @Test
        @DisplayName("если адрес формы не опознан, возвращается на форму новой единицы")
        void unknownForm() {
            addressed("/inventory/12", null);
            assertRedirect(handler.photoNotUploaded(new MultipartException("broken"), request),
                    "/inventory/new?photoError=unreadable");

            addressed("/inventory/abc/edit", null);
            assertRedirect(handler.photoNotUploaded(new MultipartException("broken"), request),
                    "/inventory/new?photoError=unreadable");

            addressed(null, null);
            assertRedirect(handler.photoNotUploaded(new MultipartException("broken"), request),
                    "/inventory/new?photoError=unreadable");
        }

        /** Адрес формы берется из внутреннего перехода, а не из текущего адреса. */
        @Test
        @DisplayName("адрес формы берется из внутреннего перехода, а не из текущего адреса")
        void forwarded() {
            addressed("/error/403", null);
            when(request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI)).thenReturn("/inventory/7/edit");
            assertRedirect(handler.photoNotUploaded(new MaxUploadSizeExceededException(1L), request),
                    "/inventory/7/edit?photoError=size");
        }
    }

    /** Любая другая ошибка показывается страницей 500 без внутренних подробностей. */
    @Test
    @DisplayName("любая другая ошибка показывается страницей 500 без внутренних подробностей")
    void unexpected() {
        addressed("/rentals", null);
        ModelAndView view = handler.unexpected(
                new IllegalStateException("jdbc connection refused, password=secret"), request);
        assertPage(view, "error/500", HttpStatus.INTERNAL_SERVER_ERROR,
                "Внутренняя ошибка сервера. Данные не изменены. Обновите страницу или вернитесь на главную.");
        assertFalse(view.getModel().toString().contains("secret"));
        assertNull(view.getModel().get("exception"));
    }

    /** Номер страницы ошибки передается в модель как число. */
    @Test
    @DisplayName("номер страницы ошибки передается в модель как число")
    void statusIsNumber() {
        ModelAndView view = handler.notFound(new ResourceNotFoundException("не найдено"));
        Object status = view.getModel().get("status");
        assertTrue(status instanceof Integer);
        assertEquals(404, status);
    }

}
