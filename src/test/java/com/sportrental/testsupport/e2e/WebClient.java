package com.sportrental.testsupport.e2e;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Браузер сквозных тестов: ходит по страницам работающего приложения по настоящему HTTP,
 * хранит печенье сессии и сам подставляет CSRF-токен в отправляемые формы.
 *
 * <p>Перенаправления не выполняются автоматически: тест видит код 302 и адрес
 * из заголовка Location, а переход делает сам методом {@link #get}.
 */
public final class WebClient implements AutoCloseable {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Pattern CSRF_INPUT = Pattern.compile("<input[^>]*\\bname=\"_csrf\"[^>]*>");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");
    private static final AtomicInteger BROWSERS = new AtomicInteger();

    private final String baseUrl;
    private final CookieManager cookies;
    private final HttpClient http;
    private final String boundary = "----sportrental-" + BROWSERS.incrementAndGet();
    private String csrfToken;

    /**
     * Создает отдельного посетителя приложения с пустым хранилищем печенья. Адрес приложения задается без пути, к
     * нему WebClient приписывает адреса страниц; завершающий слэш в адресе отбрасывается.
     *
     * @param baseUrl начало адреса всех запросов: схема, хост и порт, например http://localhost:8080
     */
    public WebClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        cookies = new CookieManager();
        http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(cookies)
                .connectTimeout(REQUEST_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Открывает страницу.
     *
     * @param path адрес страницы относительно сервера, вместе с параметрами
     * @return ответ сервера: код, адрес перенаправления и разметка
     */
    public Page get(String path) {
        return send("GET", path, HttpRequest.BodyPublishers.noBody(), null);
    }

    /**
     * Открывает страницу с дополнительным заголовком запроса: так браузер повторно просит картинку, присылая
     * сохраненный заголовок ETag.
     *
     * @param path адрес страницы относительно сервера, вместе с параметрами
     * @param name имя заголовка запроса, например If-None-Match
     * @param value значение заголовка запроса
     * @return ответ сервера: код, адрес перенаправления, заголовки и разметка
     */
    public Page getWithHeader(String path, String name, String value) {
        return send("GET", path, HttpRequest.BodyPublishers.noBody(), null, name, value);
    }

    /**
     * Переходит по адресу из ответа-перенаправления (заголовок Location ответа {@code page}).
     *
     * @param page предыдущий ответ; он должен содержать адрес перенаправления, иначе исключение
     * @return страница, открытая по адресу перехода
     */
    public Page follow(Page page) {
        if (page.location == null) {
            throw new IllegalStateException("Ответ " + page.status + " на " + page.path + " не содержит перенаправления");
        }
        return get(page.location);
    }

    /**
     * Отправляет форму с CSRF-токеном текущей сессии. Если токена еще нет (новая сессия
     * после входа, выхода или создания клиента), он берется с заранее открытой страницы.
     *
     * @param path адрес, на который отправляется форма
     * @param form поля формы с их значениями; поле _csrf добавляется, если его нет
     * @return ответ сервера на отправленную форму
     */
    public Page post(String path, Map<String, String> form) {
        Map<String, String> fields = new HashMap<>(form);
        fields.putIfAbsent("_csrf", token());
        return send("POST", path,
                HttpRequest.BodyPublishers.ofString(formEncoded(fields), StandardCharsets.UTF_8),
                "application/x-www-form-urlencoded;charset=UTF-8");
    }

    /**
     * Отправляет форму без CSRF-токена — так ведет себя чужой сайт, который пытается
     * отправить форму от имени пользователя. Приложение обязано такой запрос отклонить.
     *
     * @param path адрес, на который отправляется форма
     * @param form поля формы с их значениями
     * @return ответ сервера на форму без токена
     */
    public Page postWithoutToken(String path, Map<String, String> form) {
        return send("POST", path,
                HttpRequest.BodyPublishers.ofString(formEncoded(form), StandardCharsets.UTF_8),
                "application/x-www-form-urlencoded;charset=UTF-8");
    }

    /**
     * Отправляет форму с файлом (multipart/form-data) — как кнопку выбора фото
     * в форме инвентаря.
     *
     * @param path адрес, на который отправляется форма
     * @param form поля формы с их значениями; поле _csrf добавляется, если его нет
     * @param fileField имя поля, к которому присоединяется файл
     * @param fileName имя файла, которое попадает в запрос
     * @param content содержимое файла в виде массива байтов
     * @param contentType тип содержимого файла, например image/png
     * @return ответ сервера на отправленную форму
     */
    public Page upload(String path, Map<String, String> form, String fileField,
                       String fileName, byte[] content, String contentType) {
        Map<String, String> fields = new HashMap<>(form);
        fields.putIfAbsent("_csrf", token());
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try {
            for (Map.Entry<String, String> field : fields.entrySet()) {
                part(body, "Content-Disposition: form-data; name=\"" + field.getKey() + "\"\r\n",
                        field.getValue().getBytes(StandardCharsets.UTF_8));
            }
            part(body, "Content-Disposition: form-data; name=\"" + fileField
                            + "\"; filename=\"" + fileName + "\"\r\n"
                            + "Content-Type: " + contentType + "\r\n", content);
            body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return send("POST", path, HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()),
                "multipart/form-data; boundary=" + boundary);
    }

    /**
     * Отправляет форму входа и возвращает ответ на нее (302 при любом исходе).
     *
     * @param login логин, который вводится в форму входа
     * @param password пароль, который вводится в форму входа
     * @return ответ на форму входа, у которого тест читает адрес перехода
     */
    public Page login(String login, String password) {
        return post("/login", Map.of("username", login, "password", password));
    }

    /**
     * Отправляет форму выхода.
     *
     * @return ответ с адресом перехода на страницу входа
     */
    public Page logout() {
        return post("/logout", Map.of());
    }

    /** Забывает сессию: следующие запросы идут как от анонимного посетителя. */
    public void resetSession() {
        try {
            cookies.put(URI.create(baseUrl), Map.of());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        csrfToken = null;
    }

    @Override
    public void close() {
        resetSession();
    }

    /**
     * Отправляет HTTP-запрос к приложению и собирает ответ в объект Page. Ошибки связи оборачиваются в
     * IllegalStateException. Адрес перехода приводится к относительному, а если сессия в ответе сменилась,
     * запомненный CSRF-токен сбрасывается: токен прежней сессии больше не действует.
     *
     * @param method метод запроса: GET или POST
     * @param path адрес страницы относительно сервера, вместе с параметрами
     * @param body тело запроса
     * @param contentType тип содержимого тела; null, если тела нет
     * @param header необязательная пара «имя, значение» одного дополнительного заголовка запроса
     * @return ответ сервера с адресом перехода, приведенным к относительному
     */
    private Page send(String method, String path, HttpRequest.BodyPublisher body, String contentType,
                      String... header) {
        String session = sessionCookie();
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .method(method, body)
                .timeout(REQUEST_TIMEOUT);
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (header.length == 2) {
            request.header(header[0], header[1]);
        }
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Нет ответа от приложения по адресу " + baseUrl + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Ожидание ответа прервано: " + path, e);
        }
        rememberToken(response);
        // после входа и выхода сессия меняется, и токен старой сессии больше не действует
        if (!session.equals(sessionCookie())) {
            csrfToken = null;
        }
        return new Page(path, response.statusCode(),
                response.headers().firstValue("Location").map(WebClient::relative).orElse(null), response.body(),
                response.headers().map());
    }

    /**
     * Находит в разметке ответа скрытое поле _csrf и запоминает его значение для следующей отправки формы.
     *
     * @param response ответ сервера, в теле которого ищется скрытое поле
     */
    private void rememberToken(HttpResponse<String> response) {
        Matcher input = CSRF_INPUT.matcher(response.body());
        if (input.find()) {
            Matcher value = VALUE.matcher(input.group());
            if (value.find()) {
                csrfToken = value.group(1);
            }
        }
    }

    /**
     * Возвращает запомненный токен формы, а если токена еще нет, берет его со страницы входа, следуя за
     * перенаправлениями не более трех раз.
     *
     * @return токен текущей сессии для отправки формы
     */
    private String token() {
        if (csrfToken == null) {
            // у гостя токен есть в форме входа, у вошедшего — в форме выхода в шапке любой страницы
            Page page = get("/login");
            for (int redirects = 0; page.status == 302 && redirects < 3; redirects++) {
                page = follow(page);
            }
            csrfToken = page.csrf();
        }
        return csrfToken;
    }

    /**
     * Адрес перехода относительно сервера, даже если Location задан абсолютным URL.
     *
     * @param location адрес из заголовка Location
     * @return адрес перехода относительно сервера
     */
    private static String relative(String location) {
        if (!location.startsWith("http://") && !location.startsWith("https://")) {
            return location;
        }
        URI uri = URI.create(location);
        return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }

    /**
     * Читает из хранилища печенья идентификатор сессии JSESSIONID.
     *
     * @return значение печенья сессии или пустая строка, если его нет
     */
    private String sessionCookie() {
        return cookies.getCookieStore().get(URI.create(baseUrl)).stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID"))
                .map(cookie -> cookie.getValue())
                .findFirst().orElse("");
    }

    /**
     * Дописывает в тело multipart-запроса одну часть: границу, заголовок и содержимое.
     *
     * @param body буфер собираемого тела запроса
     * @param head заголовок части с именем поля или именем файла
     * @param content байты содержимого части
     * @throws IOException если запись в буфер не удалась
     */
    private void part(ByteArrayOutputStream body, String head, byte[] content) throws IOException {
        body.write(("--" + boundary + "\r\n" + head + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Кодирует поля формы в тело запроса вида application/x-www-form-urlencoded.
     *
     * @param form поля формы с их значениями
     * @return тело запроса, в котором имена и значения закодированы и соединены знаком равенства
     */
    private static String formEncoded(Map<String, String> form) {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> field : form.entrySet()) {
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(URLEncoder.encode(field.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8));
        }
        return body.toString();
    }

}
