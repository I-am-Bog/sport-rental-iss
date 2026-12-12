package com.sportrental.e2e;

import com.sportrental.testsupport.e2e.Page;
import com.sportrental.testsupport.e2e.WebClient;
import com.sportrental.testsupport.it.EndToEndTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Вход и выход через настоящие HTTP-запросы: перенаправление гостя, сообщение о неверном
 * пароле, блокировка после серии неудач и блокировка выключенной учетной записи,
 * возврат на запрошенную страницу после входа и защита от запросов без CSRF-токена.
 */
class AuthenticationIT extends EndToEndTestBase {

    private static final String WRONG = "wrong-password";
    private static final String WRONG_PASSWORD = "Неверный логин или пароль. Проверьте введенные данные и повторите попытку.";
    private static final String BLOCKED = "Учетная запись заблокирована. Обратитесь к администратору.";

    /** Гость, открывший защищенную страницу, направляется на вход. */
    @Test
    @DisplayName("гость, открывший защищенную страницу, направляется на вход")
    void guestIsSentToLogin() {
        try (WebClient guest = visitor()) {
            Page answer = guest.get("/inventory");
            assertEquals(302, answer.status, "гость не видит каталог, пока не вошел");
            assertTrue(answer.location.startsWith("/login"), answer.location);
            Page login = guest.follow(answer);
            assertEquals(200, login.status);
            assertTrue(login.contains("Система доступна только зарегистрированным пользователям."), login.text());
        }
    }

    /** Неверный пароль: общее сообщение, без указания, что логин существует. */
    @Test
    @DisplayName("неверный пароль: общее сообщение, без указания, что логин существует")
    void wrongPassword() {
        try (WebClient guest = visitor()) {
            Page answer = guest.login(ADMIN, WRONG);
            assertEquals("/login?error", answer.location);
            Page login = guest.follow(answer);
            assertTrue(login.contains(WRONG_PASSWORD), login.text());
            assertEquals(302, guest.get("/rentals/my").status, "с сессией гостя защищенные страницы закрыты");
        }
    }

    /** Несуществующий логин дает то же сообщение, что и неверный пароль. */
    @Test
    @DisplayName("несуществующий логин дает то же сообщение, что и неверный пароль")
    void unknownLogin() {
        try (WebClient guest = visitor()) {
            Page answer = guest.login("nobody", "whatever-1");
            assertEquals("/login?error", answer.location);
            Page login = guest.follow(answer);
            assertTrue(login.contains(WRONG_PASSWORD), login.text());
        }
    }

    /** После входа открывается страница, которую гость запросил раньше. */
    @Test
    @DisplayName("после входа открывается страница, которую гость запросил раньше")
    void loginReturnsToRequestedPage() {
        try (WebClient guest = visitor()) {
            Page sent = guest.get("/inventory?search=Salomon");
            assertEquals(302, sent.status);
            Page answer = guest.login(STAFF, passwordOf(STAFF));
            assertTrue(answer.location.startsWith("/inventory?search=Salomon"), answer.location);
            Page catalog = guest.follow(answer);
            assertEquals(200, catalog.status);
            assertTrue(catalog.contains("Вы вошли: staff (сотрудник)"), catalog.text());
            assertTrue(catalog.contains("Горные лыжи Salomon"));
        }
    }

    /** Логин не зависит от регистра. */
    @Test
    @DisplayName("логин не зависит от регистра")
    void loginIgnoresCase() {
        try (WebClient client = visitor()) {
            Page answer = client.login("Admin", passwordOf(ADMIN));
            assertEquals("/", answer.location, answer.text());
            Page page = client.follow(answer);
            assertTrue(page.contains("Вы вошли: admin (администратор)"), page.text());
        }
    }

    /** Выход закрывает сессию и показывает сообщение. */
    @Test
    @DisplayName("выход закрывает сессию и показывает сообщение")
    void logoutEndsSession() {
        try (WebClient staff = entered(STAFF)) {
            Page answer = staff.logout();
            assertEquals("/login?logout", answer.location);
            Page login = staff.follow(answer);
            assertEquals(200, login.status);
            assertTrue(login.contains("Вы вышли из системы."), login.text());
            assertEquals(302, staff.get("/inventory").status, "после выхода страницы снова закрыты");
        }
    }

    /** Вошедший пользователь при открытии страницы входа попадает на главную. */
    @Test
    @DisplayName("вошедший пользователь при открытии страницы входа попадает на главную")
    void loggedInUserLeavesLoginPage() {
        try (WebClient client = entered(CLIENT)) {
            Page answer = client.get("/login");
            assertEquals(302, answer.status);
            assertEquals("/", answer.location);
        }
    }

    /** Выключенная администратором учетная запись не входит даже с верным паролем. */
    @Test
    @DisplayName("выключенная администратором учетная запись не входит даже с верным паролем")
    void disabledAccountCannotEnter() {
        long clientUser = (long) database.scalar("SELECT id FROM users WHERE login = 'client'");
        try (WebClient admin = entered(ADMIN)) {
            Page answer = admin.post("/admin/users/" + clientUser + "/enabled?value=false", Map.of());
            assertEquals(302, answer.status, answer.text());
        }
        try (WebClient client = visitor()) {
            Page answer = client.login(CLIENT, passwordOf(CLIENT));
            assertEquals("/login?blocked", answer.location);
            Page login = client.follow(answer);
            assertTrue(login.contains(BLOCKED), login.text());
        }
    }

    /** После пяти неудач вход блокируется на 15 минут, затем разблокируется. */
    @Test
    @DisplayName("после пяти неудач вход блокируется на 15 минут, затем разблокируется")
    void fiveFailuresBlockLogin() {
        try (WebClient guest = visitor()) {
            for (int attempt = 1; attempt < 5; attempt++) {
                assertEquals("/login?error", guest.login(CLIENT, WRONG).location, "попытка " + attempt);
            }
            assertEquals("/login?attempts=15", guest.login(CLIENT, WRONG).location, "пятая неудача блокирует вход");
            Page blocked = guest.login(CLIENT, passwordOf(CLIENT));
            assertEquals("/login?attempts=15", blocked.location, "верный пароль во время блокировки не действует");
            Page page = guest.follow(blocked);
            assertTrue(page.contains("Слишком много неудачных попыток входа. Повторите через 15 мин."), page.text());

            advanceMinutes(15);
            Page answer = guest.login(CLIENT, passwordOf(CLIENT));
            assertEquals("/", answer.location, "через 15 минут вход снова открыт");
            Page home = guest.follow(answer);
            assertTrue(home.contains("Вы вошли: client (клиент)"), home.text());
        }
    }

    /** Запрос без CSRF-токена отклоняется. */
    @Test
    @DisplayName("запрос без CSRF-токена отклоняется")
    void requestWithoutCsrfTokenIsRejected() {
        try (WebClient guest = visitor()) {
            Page answer = guest.postWithoutToken("/login", Map.of("username", STAFF, "password", passwordOf(STAFF)));
            assertNotEquals("/", answer.location, "форма без токена не должна входить в систему");
            assertEquals(302, guest.get("/rentals").status, "после такого запроса пользователь остается гостем");
        }
        try (WebClient staff = entered(STAFF)) {
            Page answer = staff.postWithoutToken("/tariffs/1/delete", Map.of());
            assertEquals(403, answer.status, "вошедшему пользователю запрос без токена запрещен");
            assertEquals(7, database.count("tariffs"), "отклоненный запрос ничего не удаляет");
        }
    }

}
