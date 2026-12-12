package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * Тариф: цена часа и цена суток для категории.
 */
@Entity
@Table(name = "tariffs")
public class Tariff {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false, unique = true)
    private Category category;

    @Column(name = "price_per_hour", nullable = false, precision = 10, scale = 2)
    private BigDecimal pricePerHour;

    @Column(name = "price_per_day", nullable = false, precision = 10, scale = 2)
    private BigDecimal pricePerDay;

    /** Создает пустой тариф. Категорию и цены задает служба каталога перед сохранением. */
    public Tariff() {
    }

    /**
     * Возвращает идентификатор тарифа.
     *
     * @return идентификатор тарифа или null, если тариф еще не сохранен
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает категорию, для которой установлены цены тарифа. У категории не более одного тарифа.
     *
     * @return категория тарифа; null, если тариф еще не привязан к категории
     */
    public Category getCategory() {
        return category;
    }

    /**
     * Задает категорию, к которой относится тариф. У одной категории может быть только один тариф.
     *
     * @param category категория тарифа; null не допускается, поле обязательное
     */
    public void setCategory(Category category) {
        this.category = category;
    }

    /**
     * Возвращает цену одного часа аренды единицы этой категории. По ней же считается штраф за просрочку.
     *
     * @return цена часа, больше нуля, с двумя знаками после запятой; null, если цена не задана
     */
    public BigDecimal getPricePerHour() {
        return pricePerHour;
    }

    /**
     * Задает цену часа аренды. Служба каталога сохраняет только цену больше нуля.
     *
     * @param pricePerHour цена часа, больше нуля, с двумя знаками после запятой
     */
    public void setPricePerHour(BigDecimal pricePerHour) {
        this.pricePerHour = pricePerHour;
    }

    /**
     * Возвращает цену суток аренды единицы этой категории. Остаток срока короче суток не может стоить дороже этой
     * цены.
     *
     * @return цена суток, больше нуля, с двумя знаками после запятой; null, если цена не задана
     */
    public BigDecimal getPricePerDay() {
        return pricePerDay;
    }

    /**
     * Задает цену суток аренды. Служба каталога сохраняет только цену больше нуля.
     *
     * @param pricePerDay цена суток, больше нуля, с двумя знаками после запятой
     */
    public void setPricePerDay(BigDecimal pricePerDay) {
        this.pricePerDay = pricePerDay;
    }

    @Override
    public String toString() {
        return "Tariff{id=" + id + ", category=" + (category == null ? null : category.getName())
                + ", hour=" + pricePerHour + ", day=" + pricePerDay + "}";
    }

}
