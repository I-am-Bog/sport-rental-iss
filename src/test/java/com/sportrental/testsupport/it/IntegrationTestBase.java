package com.sportrental.testsupport.it;

import com.sportrental.testsupport.Security;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.SQLException;
import java.time.LocalDateTime;

/**
 * Общая часть интеграционных тестов: подключает контекст приложения к тестовой базе
 * из {@link TestDatabase}, открывает помощник {@link Database} на все время класса
 * и очищает состояние, которое тесты могли оставить после себя, — время на часах
 * ({@link #now()}, {@link #advanceMinutes(long)}) и пользователя в потоке теста.
 *
 * <p>Сам класс не несет аннотации контекста: сервисные тесты расширяют
 * {@link ServiceIntegrationTestBase}, сквозные — {@link EndToEndTestBase},
 * а тесты репозиториев включают {@code @DataJpaTest} у себя.
 */
public abstract class IntegrationTestBase {

    /** Помощник по базе; открыт в {@link #openDatabase()}, закрывается после всех тестов класса. */
    protected static Database database;

    /** Создает базу интеграционных тестов; помощник по базе открывается позже, перед всеми тестами класса. */
    public IntegrationTestBase() {
    }

    /**
     * Подменяет в контексте приложения адрес и учетные данные источника данных так, чтобы приложение подключилось к
     * тестовой базе, а не к базе из файлов настроек.
     *
     * @param registry реестр свойств контекста, в который записываются новые значения
     */
    @DynamicPropertySource
    static void testDatabaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestDatabase::url);
        registry.add("spring.datasource.username", TestDatabase::user);
        registry.add("spring.datasource.password", TestDatabase::password);
    }

    /**
     * Открывает помощника по базе на все время тестов класса: он работает через отдельное подключение и пригоден там,
     * где контекста Spring еще нет.
     *
     * @throws SQLException если подключиться к тестовой базе не удалось
     */
    @BeforeAll
    static void openDatabase() throws SQLException {
        database = Database.open();
    }

    /**
     * Закрывает помощника по базе после всех тестов класса вместе с его подключением.
     *
     * @throws SQLException если закрыть подключение не удалось
     */
    @AfterAll
    static void closeDatabase() throws SQLException {
        database.close();
    }

    /** Часы приложения снова показывают {@link Database#NOW}, а пользователь в потоке теста никто. */
    @BeforeEach
    void resetSharedState() {
        Security.logout();
        FixedClockConfig.CLOCK.reset();
    }

    /**
     * Текущий момент на часах приложения.
     *
     * @return время с общих часов; перед каждым тестом оно снова сбрасывается на NOW из Database
     */
    protected static LocalDateTime now() {
        return FixedClockConfig.CLOCK.now();
    }

    /**
     * Переводит часы приложения вперед; перед следующим тестом время снова равно {@link Database#NOW}.
     *
     * @param minutes число минут, на которое переводятся часы приложения
     */
    protected static void advanceMinutes(long minutes) {
        FixedClockConfig.CLOCK.advanceMinutes(minutes);
    }

}
