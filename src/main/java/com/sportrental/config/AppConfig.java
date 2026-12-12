package com.sportrental.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Общие настройки приложения: единый источник текущего времени, разрешение
 * на плановые задачи (ежедневное закрытие истекших броней) и подключение файла
 * с данными автора для страницы «Об авторе».
 */
@Configuration
@EnableScheduling
@PropertySource(value = "classpath:author.properties", encoding = "UTF-8")
public class AppConfig {

    /** Создает класс настроек приложения. */
    public AppConfig() {
    }

    /**
     * Единственный источник текущего времени: сервисы и контроллеры получают время
     * через {@link com.sportrental.service.AppTime}, а не вызывают часы напрямую.
     * В тесте этот компонент можно заменить часами с фиксированным временем.
     *
     * @return часы системного времени с часовым поясом по умолчанию
     */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

}
