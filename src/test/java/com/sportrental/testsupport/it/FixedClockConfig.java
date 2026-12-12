package com.sportrental.testsupport.it;

import com.sportrental.testsupport.TestClock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;

/**
 * Подменяет часы приложения общими для тестов часами с фиксированным временем
 * {@link Database#NOW}. Основные часы из {@code AppConfig} остаются в контексте,
 * а эти помечены как основные, поэтому {@link com.sportrental.service.AppTime}
 * и остальные компоненты получают время отсюда.
 *
 * <p>Конфигурация оформлена отдельно от классов тестов и подключается явным
 * {@code @Import}: так она не попадает в сканирование компонентов, а тесты
 * получают доступ к экземпляру {@link #CLOCK} и переводят время, когда нужно.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FixedClockConfig {

    /** Общие часы всех тестовых контекстов; время сбрасывается перед каждым тестом. */
    public static final TestClock CLOCK = new TestClock(Database.NOW);

    /** Создает конфигурацию с фиксированными часами; сами часы уже созданы как общее поле класса. */
    public FixedClockConfig() {
    }

    /**
     * Выдает в контекст общие часы с фиксированным временем вместо системных часов AppConfig. Они помечены как
     * основные, поэтому компоненты приложения берут время с них.
     *
     * @return общие часы всех тестовых контекстов
     */
    @Bean
    @Primary
    public Clock fixedClock() {
        return CLOCK;
    }

}
