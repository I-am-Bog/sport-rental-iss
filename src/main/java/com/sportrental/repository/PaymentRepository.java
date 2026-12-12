package com.sportrental.repository;

import com.sportrental.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Хранилище платежей по арендам. Кроме обычного чтения и записи загружает платежи одной аренды или списка аренд и
 * считает сумму платежей за период для выручки.
 */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    /**
     * Загружает платежи одной аренды по возрастанию идентификатора, то есть в порядке записи.
     *
     * @param rentalId идентификатор аренды
     * @return список платежей аренды; пустой список, если по аренде нет платежей
     */
    List<Payment> findByRentalIdOrderByIdAsc(Long rentalId);

    /**
     * Платежи списка аренд одним запросом, для столбца с оплатами в таблице.
     *
     * @param rentalIds идентификаторы аренд, платежи которых загружаются
     * @return список платежей указанных аренд по возрастанию идентификатора; пустой список, если платежей нет
     */
    List<Payment> findByRentalIdInOrderByIdAsc(Collection<Long> rentalIds);

    /**
     * Сумма всех платежей, проведенных за период от from (включительно) до to (не включая).
     *
     * @param from начало периода; платежи в этот момент учитываются
     * @param to конец периода; платежи в этот момент не учитываются
     * @return сумма платежей за период или null, если за период нет ни одного платежа
     */
    @Query("select sum(p.amount) from Payment p where p.paidAt >= :from and p.paidAt < :to")
    BigDecimal sumAmountBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

}
