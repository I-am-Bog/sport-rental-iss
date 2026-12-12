package com.sportrental;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Точка входа приложения: запускает встроенный сервер и подключает все пакеты проекта.
 */
@SpringBootApplication
public class RentalApplication {

    /** Создает экземпляр класса приложения; вся настройка выполняется Spring Boot при запуске. */
    public RentalApplication() {
    }

    /**
     * Запускает приложение: поднимает встроенный сервер и инициализирует все компоненты Spring.
     *
     * @param args аргументы командной строки; Spring Boot читает из них параметры, например профиль
     */
    public static void main(String[] args) {
        SpringApplication.run(RentalApplication.class, args);
    }

}
