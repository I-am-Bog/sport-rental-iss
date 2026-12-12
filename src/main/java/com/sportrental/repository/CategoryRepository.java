package com.sportrental.repository;

import com.sportrental.model.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Хранилище категорий инвентаря. Кроме обычного чтения и записи находит категорию по названию без учета регистра: так
 * при создании и переименовании категории проверяют, что название не занято.
 */
public interface CategoryRepository extends JpaRepository<Category, Long> {

    /**
     * Загружает все категории по алфавиту для фильтра каталога и формы единицы инвентаря.
     *
     * @return список всех категорий по возрастанию названия; пустой список, если категорий нет
     */
    List<Category> findAllByOrderByNameAsc();

    /**
     * Находит категорию по названию без учета регистра букв.
     *
     * @param name искомое название категории в любом регистре
     * @return категория с таким названием или Optional.empty, если категории с ним нет
     */
    Optional<Category> findByNameIgnoreCase(String name);

    /**
     * Проверяет, существует ли категория с заданным названием без учета регистра букв.
     *
     * @param name название категории в любом регистре
     * @return истина, если такая категория уже есть; ложь, если название свободно
     */
    boolean existsByNameIgnoreCase(String name);

}
