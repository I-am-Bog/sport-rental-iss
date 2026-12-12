package com.sportrental;

import com.sportrental.service.RentalService;
import com.sportrental.testsupport.Security;
import com.sportrental.testsupport.it.ContextRecorder;
import com.sportrental.testsupport.it.IntegrationTestBase;
import com.sportrental.testsupport.it.TestDatabase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.domain.PageRequest;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Запуск приложения таким же образом, как при {@code java -jar}: метод {@code main},
 * пустая база, настоящие скрипты инициализации. Проверяет, что приложение само создает
 * схему, загружает обязательные и демонстрационные данные, подкладывает демо-фото
 * и что у загруженных учетных записей работают пароли из README.
 */
class ApplicationStartupIT extends IntegrationTestBase {

    /** Main запускает приложение на пустой базе и заполняет ее целиком. */
    @Test
    @DisplayName("main запускает приложение на пустой базе и заполняет ее целиком")
    void mainStartsApplicationOnEmptyDatabase() {
        database.dropSchema();
        assertEquals(0L, database.tableCount(), "база должна начинаться без таблиц");

        RentalApplication.main(new String[]{
                "--spring.datasource.url=" + TestDatabase.url(),
                "--spring.datasource.username=" + TestDatabase.user(),
                "--spring.datasource.password=" + TestDatabase.password(),
                "--spring.docker.compose.enabled=false",
                "--server.port=0"});

        ConfigurableApplicationContext app = ContextRecorder.last();
        assertNotNull(app, "контекст запущенного приложения должен быть доступен тесту");
        try {
            assertTrue(app.isActive());
            assertEquals(9L, database.tableCount(), "schema.sql создает девять таблиц");

            assertEquals(3, database.count("roles"), "роли: клиент, сотрудник, администратор");
            assertEquals(3, database.count("users"), "admin, staff и client");
            assertEquals(10, database.count("customers"));
            assertEquals(7, database.count("categories"));
            assertEquals(7, database.count("tariffs"));
            assertEquals(28, database.count("inventory_items"));
            assertEquals(17, database.count("rentals"));
            assertEquals(17, database.count("payments"));
            assertEquals(28, database.count("item_photos"), "у каждой демо-единицы должен быть снимок");

            UserDetailsService accounts = app.getBean(UserDetailsService.class);
            PasswordEncoder encoder = app.getBean(PasswordEncoder.class);
            assertAccount(accounts, encoder, "admin", "ROLE_ADMIN");
            assertAccount(accounts, encoder, "staff", "ROLE_STAFF");
            assertAccount(accounts, encoder, "client", "ROLE_CLIENT");

            assertEquals("Рубцов Богдан Денисович", database.scalar(
                    "SELECT u.full_name FROM users u JOIN roles r ON r.id = u.role_id WHERE r.name = 'ADMIN'"));

            RentalService rentals = app.getBean(RentalService.class);
            assertThrows(AuthenticationCredentialsNotFoundException.class,
                    () -> rentals.search(null, null, null, PageRequest.of(0, 10)),
                    "сервисы требуют входа в систему");
            Security.login("admin", "ADMIN");
            assertEquals(17, rentals.search(null, null, null, PageRequest.of(0, 10)).getTotalElements(),
                    "сервис читает демо-аренды из созданной базы");
        } finally {
            app.close();
        }
    }

    /**
     * Проверяет учетную запись, созданную приложением при запуске: пароль из README подходит к сохраненному хешу, а
     * ролей у записи ровно одна.
     *
     * @param accounts служба учетных записей запущенного приложения
     * @param encoder кодировщик паролей приложения, им сверяется пароль
     * @param login логин демо-учетной записи; ее пароль — тот же логин с добавленным числом 123
     * @param role единственная роль записи, например ROLE_ADMIN
     */
    private static void assertAccount(UserDetailsService accounts, PasswordEncoder encoder,
                                       String login, String role) {
        UserDetails user = accounts.loadUserByUsername(login);
        assertTrue(encoder.matches(login + "123", user.getPassword()),
                "пароль " + login + "123 должен подходить к учетной записи " + login);
        Set<String> roles = user.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        assertEquals(Set.of(role), roles);
    }

}
