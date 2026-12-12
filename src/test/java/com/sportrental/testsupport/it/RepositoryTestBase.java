package com.sportrental.testsupport.it;

import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;

/**
 * Базовый класс тестов репозиториев: срез {@code @DataJpaTest} подключается к настоящей
 * PostgreSQL из {@link TestDatabase} вместо встроенной базы в памяти, чтобы проверялись
 * настоящие SQL- и JPQL-запросы, а не диалект H2.
 *
 * <p>Тест класса выполняется в транзакции, которая откатывается в конце, поэтому
 * свои записи тесты создают сами после {@code deleteAll()} и не мешают другим.
 * Схема создается заранее: срез не выполняет скрипты инициализации приложения.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
public abstract class RepositoryTestBase extends IntegrationTestBase {

    /**
     * Менеджер сущностей теста: им сбрасывают накопленные изменения в базу командой flush и очищают память транзакции
     * командой clear, чтобы запрос репозитория шел в базу, а не в память.
     */
    @Autowired
    protected TestEntityManager entityManager;

    /** Создает базу тестов репозиториев; схема базы создается позже, перед всеми тестами класса. */
    public RepositoryTestBase() {
    }

    /**
     * Создает таблицы, ограничения и индексы скриптом schema.sql перед всеми тестами класса: срез тестов репозиториев
     * не выполняет скрипты инициализации приложения.
     */
    @BeforeAll
    static void ensureSchema() {
        database.schema();
    }

}
