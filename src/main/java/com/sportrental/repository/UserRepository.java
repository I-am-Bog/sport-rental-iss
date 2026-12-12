package com.sportrental.repository;

import com.sportrental.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Хранилище учетных записей. Кроме обычного чтения и записи содержит поиск по логину, проверку занятости логина,
 * учетные записи одной карточки клиента и поиск с фильтрами для таблицы пользователей.
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Учетная запись по логину в нижнем регистре (логины хранятся только так).
     *
     * @param login логин в нижнем регистре
     * @return учетная запись или Optional.empty, если записи с таким логином нет
     */
    Optional<User> findByLogin(String login);

    /**
     * Проверка занятости логина без учета регистра: передается логин в любом регистре.
     *
     * @param login логин в любом регистре
     * @return истина, если запись с таким логином уже есть; ложь, если логин свободен
     */
    boolean existsByLoginIgnoreCase(String login);

    /**
     * Учетные записи, привязанные к карточке клиента: блокируются при удалении карточки.
     *
     * @param customerId идентификатор карточки клиента
     * @return список учетных записей, привязанных к карточке; пустой список, если у карточки нет записей
     */
    List<User> findAllByCustomerId(Long customerId);

    /**
     * Поиск учетных записей по логину, имени клиента или ФИО сотрудника с фильтром по роли
     * и признаку блокировки. Параметр search содержит символы подстановки % и уже приведен
     * к нижнему регистру, пустой поиск передается как null. Значение связывается как параметр
     * и не попадает в текст запроса.
     *
     * @param search готовый шаблон LIKE с символами % по краям и экранированными знаками % и _, им сравниваются
     *          логин, имя клиента и фамилия сотрудника; null, если поиск пуст
     * @param roleId идентификатор роли, по которой отбираются записи; null, если фильтр по роли не задан
     * @param enabled признак блокировки, по которому отбираются записи: истина для включенных, ложь для
     *          заблокированных; null, если фильтр не задан
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница с учетными записями, подходящими под фильтры; страница без записей, если совпадений нет
     */
    @Query("""
            select u from User u
            left join u.customer c
            join u.role r
            where (:search is null
                   or u.login ilike :search escape '\\'
                   or c.fullName ilike :search escape '\\'
                   or u.fullName ilike :search escape '\\')
              and (:roleId is null or r.id = :roleId)
              and (:enabled is null or u.enabled = :enabled)
            """)
    Page<User> search(@Param("search") String search,
                      @Param("roleId") Long roleId,
                      @Param("enabled") Boolean enabled,
                      Pageable pageable);

}
