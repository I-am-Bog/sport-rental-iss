package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Платеж по аренде: оплата аренды или штраф. Относится к одной аренде.
 */
@Entity
@Table(name = "payments")
public class Payment {

    /** Вид платежа. */
    public enum Kind {
        /**
         * Оплата аренды: стоимость за время от выдачи до планового возврата. Проводится в момент выдачи инвентаря.
         */
        RENT("Оплата аренды"),
        /**
         * Штраф за просрочку: начисляется при приеме, если инвентарь возвращен позже планового срока. Каждый начатый
         * просроченный час стоит цену часа, умноженную на коэффициент K.
         */
        LATE_FEE("Штраф за просрочку"),
        /** Штраф за повреждение: сумму вносит сотрудник при приеме инвентаря. */
        DAMAGE_FEE("Штраф за повреждение");

        private final String label;

        /**
         * Создает вид платежа с русским названием.
         *
         * @param label русское название вида платежа, например «Оплата аренды»
         */
        Kind(String label) {
            this.label = label;
        }

        /**
         * Возвращает русское название вида платежа, им подписывается платеж в таблице аренд.
         *
         * @return название вида платежа на русском языке: «Оплата аренды», «Штраф за просрочку» или «Штраф за
         *          повреждение»
         */
        public String getLabel() {
            return label;
        }
    }

    /**
     * Создает пустой платеж. Аренду, сумму, вид и время проведения задает служба аренд перед сохранением.
     */
    public Payment() {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rental_id", nullable = false)
    private Rental rental;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Kind kind;

    @Column(name = "paid_at", nullable = false)
    private LocalDateTime paidAt;

    /**
     * Возвращает идентификатор платежа.
     *
     * @return идентификатор платежа или null, если платеж еще не сохранен
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает аренду, к которой относится платеж. Платеж всегда относится ровно к одной аренде.
     *
     * @return аренда платежа; null, если платеж еще не привязан к аренде
     */
    public Rental getRental() {
        return rental;
    }

    /**
     * Задает аренду, по которой проведен платеж.
     *
     * @param rental аренда платежа; null не допускается, поле обязательное
     */
    public void setRental(Rental rental) {
        this.rental = rental;
    }

    /**
     * Возвращает сумму платежа с двумя знаками после запятой. Сумма всегда положительная: база не принимает нулевой
     * или отрицательный платеж.
     *
     * @return сумма платежа, больше нуля; null у платежа без суммы
     */
    public BigDecimal getAmount() {
        return amount;
    }

    /**
     * Задает сумму платежа. Служба аренд округляет сумму до двух знаков после запятой и сохраняет только
     * положительную.
     *
     * @param amount сумма платежа, положительная, с двумя знаками после запятой
     */
    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    /**
     * Возвращает вид платежа: оплата аренды или один из штрафов.
     *
     * @return вид платежа; null, если вид не задан
     */
    public Kind getKind() {
        return kind;
    }

    /**
     * Задает вид платежа.
     *
     * @param kind вид платежа
     */
    public void setKind(Kind kind) {
        this.kind = kind;
    }

    /**
     * Возвращает время проведения платежа. Для оплаты аренды это время выдачи инвентаря, для штрафов время приема; по
     * этому времени считается выручка за период.
     *
     * @return время проведения платежа; null, если время не задано
     */
    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    /**
     * Задает время проведения платежа.
     *
     * @param paidAt время проведения платежа
     */
    public void setPaidAt(LocalDateTime paidAt) {
        this.paidAt = paidAt;
    }

}
