package com.sportrental.testsupport.it;

import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * База данных для интеграционных и сквозных тестов (классы {@code *IT}, их запускает Failsafe).
 *
 * <p>Тестам нужна настоящая PostgreSQL: схема, ограничения и запросы написаны под нее.
 * Адрес базы выбирается по порядку:
 * <ul>
 *   <li>задана переменная окружения {@code TEST_DB_URL} — берется указанная база, пользователь
 *       и пароль читаются из {@code TEST_DB_USER} и {@code TEST_DB_PASSWORD} (по умолчанию
 *       {@code rental} и {@code rental}). Тесты полностью очищают таблицы этой базы, поэтому
 *       нужно указывать отдельную тестовую базу, а не рабочую;</li>
 *   <li>иначе, если доступен Docker, тесты сами поднимают контейнер {@code postgres:17}
 *       через Testcontainers и останавливают его при завершении виртуальной машины;</li>
 *   <li>иначе запуск заканчивается ошибкой с подсказкой, как задать базу.</li>
 * </ul>
 */
public final class TestDatabase {

    /** Имя пользователя базы по умолчанию: с ним создают контейнер и подключаются к базе без своего пользователя. */
    public static final String DEFAULT_USER = "rental";
    /** Пароль базы по умолчанию: с ним создают контейнер и подключаются к базе без своего пароля. */
    public static final String DEFAULT_PASSWORD = "rental";

    private static final String IMAGE = "postgres:17";
    private static final String DATABASE = "sportrental";

    private static PostgreSQLContainer<?> container;

    /** Закрытый конструктор: класс только хранит контейнер с базой, экземпляры не создаются. */
    private TestDatabase() {
    }

    /**
     * JDBC-адрес базы для тестов.
     *
     * @return адрес из TEST_DB_URL, иначе адрес контейнера, который стартует при первом обращении
     */
    public static synchronized String url() {
        String url = System.getenv("TEST_DB_URL");
        if (url != null && !url.isBlank()) {
            return url;
        }
        return container().getJdbcUrl();
    }

    /**
     * Имя пользователя базы для тестов.
     *
     * @return значение TEST_DB_USER, а без него — имя пользователя по умолчанию
     */
    public static String user() {
        String user = System.getenv("TEST_DB_USER");
        if (user != null && !user.isBlank()) {
            return user;
        }
        PostgreSQLContainer<?> running = container;
        return running == null ? DEFAULT_USER : running.getUsername();
    }

    /**
     * Пароль пользователя базы для тестов.
     *
     * @return значение TEST_DB_PASSWORD, а без него — пароль по умолчанию
     */
    public static String password() {
        String password = System.getenv("TEST_DB_PASSWORD");
        if (password != null && !password.isBlank()) {
            return password;
        }
        PostgreSQLContainer<?> running = container;
        return running == null ? DEFAULT_PASSWORD : running.getPassword();
    }

    /**
     * Возвращает контейнер с тестовой базой, поднимая его при первом обращении, и регистрирует остановку контейнера
     * на завершение виртуальной машины. Без Docker выбрасывается IllegalStateException с подсказкой, как задать базу.
     *
     * @return запущенный контейнер PostgreSQL, один на все тесты
     */
    private static PostgreSQLContainer<?> container() {
        if (container == null) {
            if (!DockerClientFactory.instance().isDockerAvailable()) {
                throw new IllegalStateException("Интеграционным тестам нужна PostgreSQL. Задайте переменные окружения "
                        + "TEST_DB_URL, TEST_DB_USER и TEST_DB_PASSWORD (отдельная тестовая база: тесты очищают "
                        + "ее таблицы) или запустите Docker, чтобы тесты подняли контейнер " + IMAGE + " сами.");
            }
            PostgreSQLContainer<?> started = new PostgreSQLContainer<>(IMAGE)
                    .withDatabaseName(DATABASE)
                    .withUsername(DEFAULT_USER)
                    .withPassword(DEFAULT_PASSWORD);
            started.start();
            Runtime.getRuntime().addShutdownHook(new Thread(started::stop, "testcontainers-stop"));
            container = started;
        }
        return container;
    }

}
