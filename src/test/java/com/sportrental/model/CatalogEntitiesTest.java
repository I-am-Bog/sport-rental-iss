package com.sportrental.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.customer;
import static com.sportrental.testsupport.Fixtures.item;
import static com.sportrental.testsupport.Fixtures.payment;
import static com.sportrental.testsupport.Fixtures.rental;
import static com.sportrental.testsupport.Fixtures.tariff;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверка карточки клиента, платежа, категории, тарифа и фото: поля и подписи для страниц. */
class CatalogEntitiesTest {

    /** Карточка клиента хранит данные и пометку удаления. */
    @Test
    @DisplayName("карточка клиента хранит данные и пометку удаления")
    void customerCard() {
        Customer fresh = new Customer();
        assertNull(fresh.getId());
        assertNull(fresh.getFullName());
        assertNull(fresh.getPhone());
        assertNull(fresh.getEmail());
        assertFalse(fresh.isDeleted());

        Customer ivanov = customer(5L, "Иванов Пётр Сергеевич");
        assertEquals("+7 900 000-00-05", ivanov.getPhone());
        ivanov.setPhone("+7 900 000-00-11");
        ivanov.setEmail("mail@example.ru");
        ivanov.setDeleted(true);

        assertEquals(5L, ivanov.getId());
        assertEquals("Иванов Пётр Сергеевич", ivanov.getFullName());
        assertEquals("+7 900 000-00-11", ivanov.getPhone());
        assertEquals("mail@example.ru", ivanov.getEmail());
        assertTrue(ivanov.isDeleted());
        assertEquals("Иванов Пётр Сергеевич (удалён)", ivanov.getDisplayLabel());
        assertEquals("Customer{id=5, fullName='Иванов Пётр Сергеевич', deleted}", ivanov.toString());

        ivanov.setDeleted(false);
        assertEquals("Иванов Пётр Сергеевич", ivanov.getDisplayLabel());
        assertEquals("Customer{id=5, fullName='Иванов Пётр Сергеевич'}", ivanov.toString());
    }

    /** Платеж связан с арендой, виды платежей имеют названия. */
    @Test
    @DisplayName("платеж связан с арендой, виды платежей имеют названия")
    void paymentRecord() {
        assertEquals("Оплата аренды", Payment.Kind.RENT.getLabel());
        assertEquals("Штраф за просрочку", Payment.Kind.LATE_FEE.getLabel());
        assertEquals("Штраф за повреждение", Payment.Kind.DAMAGE_FEE.getLabel());
        assertEquals(3, Payment.Kind.values().length);

        Payment fresh = new Payment();
        assertNull(fresh.getId());
        assertNull(fresh.getRental());
        assertNull(fresh.getAmount());
        assertNull(fresh.getKind());
        assertNull(fresh.getPaidAt());

        Rental rental = rental(1L, customer(5L, "Иванов Пётр Сергеевич"),
                item(101L, "SKI-001", "Горные лыжи Salomon", category(1L, "Лыжи")),
                LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 11, 10, 0),
                Rental.Status.RETURNED);
        Payment payment = payment(2L, rental, "1200.00", Payment.Kind.RENT);
        payment.setRental(rental);
        payment.setAmount(new BigDecimal("300.00"));
        payment.setKind(Payment.Kind.LATE_FEE);
        payment.setPaidAt(LocalDateTime.of(2026, 12, 11, 10, 30));

        assertEquals(2L, payment.getId());
        assertSame(rental, payment.getRental());
        assertEquals(new BigDecimal("300.00"), payment.getAmount());
        assertEquals(Payment.Kind.LATE_FEE, payment.getKind());
        assertEquals(LocalDateTime.of(2026, 12, 11, 10, 30), payment.getPaidAt());
    }

    /** Категория и тариф хранят названия и цены. */
    @Test
    @DisplayName("категория и тариф хранят названия и цены")
    void categoryAndTariff() {
        Category freshCategory = new Category();
        assertNull(freshCategory.getId());
        assertNull(freshCategory.getName());
        assertNull(freshCategory.getTariff());

        Category ski = category(1L, "Лыжи");
        Tariff tariff = tariff(10L, ski, "200.00", "1000.00");
        ski.setName("Горные лыжи");
        ski.setTariff(tariff);
        tariff.setPricePerHour(new BigDecimal("250.00"));
        tariff.setPricePerDay(new BigDecimal("1100.00"));

        assertEquals(1L, ski.getId());
        assertEquals("Горные лыжи", ski.getName());
        assertSame(tariff, ski.getTariff());
        assertEquals(10L, tariff.getId());
        assertSame(ski, tariff.getCategory());
        assertEquals(new BigDecimal("250.00"), tariff.getPricePerHour());
        assertEquals(new BigDecimal("1100.00"), tariff.getPricePerDay());
        assertEquals("Category{id=1, name='Горные лыжи'}", ski.toString());
        assertEquals("Tariff{id=10, category=Горные лыжи, hour=250.00, day=1100.00}", tariff.toString());

        Tariff orphan = new Tariff();
        assertNull(orphan.getId());
        assertNull(orphan.getCategory());
        assertNull(orphan.getPricePerHour());
        assertNull(orphan.getPricePerDay());
        assertEquals("Tariff{id=null, category=null, hour=null, day=null}", orphan.toString());
    }

    /** Фото хранится вместе с номером единицы и типом содержимого. */
    @Test
    @DisplayName("фото хранится вместе с номером единицы и типом содержимого")
    void photo() {
        ItemPhoto fresh = new ItemPhoto();
        assertNull(fresh.getItemId());
        assertNull(fresh.getData());
        assertNull(fresh.getContentType());

        ItemPhoto photo = new ItemPhoto();
        photo.setItemId(7L);
        photo.setData(new byte[]{1, 2, 3});
        photo.setContentType("image/jpeg");
        assertEquals(7L, photo.getItemId());
        assertEquals(3, photo.getData().length);
        assertEquals(1, photo.getData()[0]);
        assertEquals("image/jpeg", photo.getContentType());
    }

}
