package com.sportrental.repository;

import com.sportrental.model.Tariff;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Хранилище тарифов. Тариф находится по категории, а список тарифов читается вместе с категориями, чтобы страница
 * тарифов не делала лишних запросов.
 */
public interface TariffRepository extends JpaRepository<Tariff, Long> {

    /**
     * Находит тариф категории по идентификатору категории. У категории не более одного тарифа.
     *
     * @param categoryId идентификатор категории
     * @return тариф категории или Optional.empty, если у категории нет тарифа
     */
    Optional<Tariff> findByCategoryId(Long categoryId);

    /**
     * Все тарифы вместе с категориями, поиск по названию категории. Параметр search содержит
     * символы %, приведен к нижнему регистру, а пустой поиск передается как null.
     *
     * @param search готовый шаблон LIKE с символами % по краям и экранированными знаками % и _; null, если поиск
     *          пуст, тогда возвращаются все тарифы
     * @return список тарифов вместе с их категориями; пустой список, если совпадений нет
     */
    @Query("""
            select t from Tariff t
            join fetch t.category c
            where :search is null or c.name ilike :search escape '\\'
            """)
    List<Tariff> searchWithCategory(@Param("search") String search);

}
