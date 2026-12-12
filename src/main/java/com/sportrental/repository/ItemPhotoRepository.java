package com.sportrental.repository;

import com.sportrental.model.ItemPhoto;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Хранилище фото инвентаря. Фото хранится в базе отдельной записью, а не в самой единице: списки каталога не
 * перечитывают картинки, и картинка загружается только когда браузер ее запрашивает.
 */
public interface ItemPhotoRepository extends JpaRepository<ItemPhoto, Long> {

    /**
     * Находит фото единицы инвентаря по идентификатору единицы. У единицы может быть только одно фото.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return фото единицы или Optional.empty, если фото не загружено
     */
    Optional<ItemPhoto> findByItemId(Long itemId);

    /**
     * Проверяет, есть ли у единицы инвентаря фото; так служба фото узнает, что удалять нечего.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return истина, если фото есть; ложь, если у единицы нет фото
     */
    boolean existsByItemId(Long itemId);

    /**
     * Загружает фото единиц из списка одним запросом. Так плиточный каталог узнает, у каких единиц есть картинка.
     *
     * @param itemIds идентификаторы единиц инвентаря
     * @return список фото единиц из itemIds; пустой список, если ни у одной из них нет фото
     */
    List<ItemPhoto> findByItemIdIn(Collection<Long> itemIds);

    /**
     * Удаляет фото единицы инвентаря. Запрос изменения выполняется внутри транзакции службы фото.
     *
     * @param itemId идентификатор единицы, фото которой удаляется
     */
    void deleteByItemId(Long itemId);

}
