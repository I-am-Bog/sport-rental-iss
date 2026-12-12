package com.sportrental.testsupport.it;

import com.sportrental.service.RentalService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Базовый класс сервисных интеграционных тестов: полный контекст приложения,
 * настоящая база и часы с фиксированным временем, а встроенный сервер не нужен —
 * тесты вызывают сервисы напрямую, минуя контроллеры.
 *
 * <p>Тесты сами решают, когда загрузить демо-данные ({@link Database#demoData()})
 * и работают ли они в транзакции с откатом или с фиксацией.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockConfig.class)
public abstract class ServiceIntegrationTestBase extends IntegrationTestBase {

    /** Сервис аренд приложения с настоящей базой; им тесты выполняют выдачу, возврат и поиск аренд. */
    @Autowired
    protected RentalService rentalService;

    /** Кодировщик паролей приложения; им при необходимости готовят хеш пароля для новой учетной записи. */
    @Autowired
    protected PasswordEncoder passwordEncoder;

    /** Создает базу сервисных интеграционных тестов; контекст приложения запускается вместе с тестовым классом. */
    public ServiceIntegrationTestBase() {
    }

}
