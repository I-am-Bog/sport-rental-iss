package com.sportrental.testsupport.it;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Запоминает контекст, который создал {@code SpringApplication.run}: так тест запуска
 * приложения через {@code RentalApplication.main} получает доступ к запущенному
 * контексту и может закрыть его. Подключается файлом {@code META-INF/spring.factories}
 * в тестовых ресурсах, потому что {@code main} нельзя передать настроек теста иначе.
 */
public final class ContextRecorder implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static volatile ConfigurableApplicationContext last;

    /** Создает инициализатор без настроек: он только запоминает контекст, созданный при запуске приложения. */
    public ContextRecorder() {
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        last = context;
    }

    /**
     * Контекст, запущенный последним; null, если приложение еще не запускали.
     *
     * @return запомненный контекст, из которого тест берет компоненты приложения
     */
    public static ConfigurableApplicationContext last() {
        return last;
    }

}
