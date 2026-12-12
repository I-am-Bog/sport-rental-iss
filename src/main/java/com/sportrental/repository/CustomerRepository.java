package com.sportrental.repository;

import com.sportrental.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Хранилище карточек клиентов. Кроме обычного чтения и записи содержит поиск по имени, телефону и почте постранично и
 * два списка по алфавиту для форм: со всеми клиентами и только с действующими.
 */
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /**
     * Поиск клиентов по имени, телефону или почте. Параметр search содержит символы %, приведен
     * к нижнему регистру, а пустой поиск передается как null.
     *
     * @param search готовый шаблон LIKE с символами % по краям и экранированными знаками % и _; null, если поиск пуст
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница с найденными клиентами, включая удаленные карточки; страница без записей, если совпадений нет
     */
    @Query("""
            select c from Customer c
            where (:search is null
                   or c.fullName ilike :search escape '\\'
                   or c.phone ilike :search escape '\\'
                   or c.email ilike :search escape '\\')
            """)
    Page<Customer> search(@Param("search") String search, Pageable pageable);

    /**
     * Все клиенты по алфавиту, включая удаленные карточки (нужно для истории аренд).
     *
     * @return список всех клиентов по алфавиту, включая удаленные карточки; пустой список, если клиентов нет
     */
    List<Customer> findAllByOrderByFullNameAsc();

    /**
     * Действующие карточки клиентов по алфавиту, для списков выбора в формах.
     *
     * @return список действующих клиентов по алфавиту, без удаленных карточек; пустой список, если действующих
     *          клиентов нет
     */
    List<Customer> findByDeletedFalseOrderByFullNameAsc();

}
