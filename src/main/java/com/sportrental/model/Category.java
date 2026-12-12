package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/**
 * Категория инвентаря, например лыжи или велосипеды.
 * Включает много единиц инвентаря и связана с тарифом.
 */
@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    /** Тариф категории: цены часа и суток. */
    @OneToOne(mappedBy = "category", fetch = FetchType.LAZY)
    private Tariff tariff;

    /**
     * Создает пустую категорию. Название задает служба каталога перед сохранением, а идентификатор присваивает база
     * данных.
     */
    public Category() {
    }

    /**
     * Возвращает идентификатор категории. Его присваивает база данных при первом сохранении, дальше значение не
     * меняется.
     *
     * @return идентификатор категории или null, если категория еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает название категории, например «Лыжи». Название уникально: служба каталога не дает сохранить вторую
     * категорию с тем же названием, даже записанным в другом регистре букв.
     *
     * @return название категории, до 100 символов; null, если название еще не задано
     */
    public String getName() {
        return name;
    }

    /**
     * Задает название категории. Перед сохранением служба каталога проверяет, что название не занято другой
     * категорией.
     *
     * @param name новое название категории, до 100 символов, без пробелов по краям
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Возвращает тариф категории с ценой часа и ценой суток, по нему считается стоимость аренды любой единицы этой
     * категории. Тариф подгружается при первом обращении.
     *
     * @return тариф категории или null, если у категории еще нет тарифа
     */
    public Tariff getTariff() {
        return tariff;
    }

    /**
     * Задает тариф, связанный с категорией. Связь хранится на стороне тарифа, поэтому в базе меняется поле category
     * тарифа.
     *
     * @param tariff тариф категории или null, если тарифа нет
     */
    public void setTariff(Tariff tariff) {
        this.tariff = tariff;
    }

    @Override
    public String toString() {
        return "Category{id=" + id + ", name='" + name + "'}";
    }

}
