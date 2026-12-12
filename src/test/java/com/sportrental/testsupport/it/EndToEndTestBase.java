package com.sportrental.testsupport.it;

import com.sportrental.job.DemoPhotoLoader;
import com.sportrental.service.LoginAttemptService;
import com.sportrental.testsupport.e2e.Page;
import com.sportrental.testsupport.e2e.WebClient;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Базовый класс сквозных тестов: приложение запускается целиком со встроенным сервером
 * на свободном порту, а тесты работают с ним по настоящему HTTP, как посетитель в браузере.
 *
 * <p>Перед каждым тестом база приводится к демо-данным приложения (сроки аренд отсчитаны
 * от {@link Database#NOW}), а счетчики неудачных попыток входа обнуляются — иначе один
 * тест блокировал бы вход следующему.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(FixedClockConfig.class)
public abstract class EndToEndTestBase extends IntegrationTestBase {

    /** Логины демо-данных, под которыми тесты входят в систему. */
    protected static final String ADMIN = "admin";
    /** Логин демо-учетной записи сотрудника. */
    protected static final String STAFF = "staff";
    /** Логин демо-учетной записи клиента. */
    protected static final String CLIENT = "client";
    private static final List<String> DEMO_LOGINS = List.of(ADMIN, STAFF, CLIENT);

    /** Номер порта, на котором встроенный сервер принимает запросы; назначается после запуска сервера. */
    @LocalServerPort
    protected int port;

    @Autowired
    private LoginAttemptService loginAttempts;

    @Autowired
    private DemoPhotoLoader demoPhotos;

    /** Создает базу сквозных тестов; подготовку приложения и базы выполняют Spring Boot и методы перед тестами. */
    public EndToEndTestBase() {
    }

    /**
     * Заменяет перед каждым тестом содержимое базы демонстрационными данными приложения и загружает демо-фото заново:
     * при запуске приложения их загрузил обработчик события готовности, а после замены данных фото потеряны.
     */
    @BeforeEach
    void loadDemoData() {
        database.demoData();
        // при старте приложения демо-фото загружает обработчик ApplicationReadyEvent; после
        // перезагрузки демо-данных они потеряны, поэтому загрузка повторяется вручную
        demoPhotos.load();
    }

    /**
     * Перед каждым тестом сбрасывает счетчики неудачных попыток входа для трех демо-логинов, регистрируя для каждого
     * успешный вход: иначе один тест блокировал бы вход следующему.
     */
    @BeforeEach
    void clearLoginAttempts() {
        for (String login : DEMO_LOGINS) {
            loginAttempts.succeeded(login);
        }
    }

    /**
     * Адрес работающего приложения без завершающего слэша.
     *
     * @return начало адреса для WebClient; к нему приписываются адреса страниц
     */
    protected String baseUrl() {
        return "http://localhost:" + port;
    }

    /**
     * Новый посетитель без сессии.
     *
     * @return новый браузер без печенья сессии; его закрывают методом close
     */
    protected WebClient visitor() {
        return new WebClient(baseUrl());
    }

    /**
     * Новый посетитель, который входит в систему под демо-учетной записью.
     *
     * @param login логин демо-учетной записи, под которой нужно войти
     * @return браузер с открытым сеансом; если вход не дал код 302, тест сразу падает
     */
    protected WebClient entered(String login) {
        WebClient client = visitor();
        Page answer = client.login(login, passwordOf(login));
        assertEquals(302, answer.status, "Вход заканчивается перенаправлением, а получен ответ: " + answer.text());
        return client;
    }

    /**
     * Пароль демо-учетной записи (из README: admin/admin123, staff/staff123, client/client123).
     *
     * @param login логин демо-учетной записи, для которой нужен пароль
     * @return логин с добавленным числом 123
     */
    protected static String passwordOf(String login) {
        return login + "123";
    }

}
