package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Фотография единицы инвентаря для плиточного вида каталога. Хранится отдельной строкой,
 * а не в самой единице: тогда списки каталога не перечитывают картинки, а фото загружается
 * только когда браузер просит его для карточки. Картинка приведена к формату JPEG
 * и уменьшена до 900 пикселей по большей стороне.
 */
@Entity
@Table(name = "item_photos")
public class ItemPhoto {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "data", nullable = false, columnDefinition = "bytea")
    private byte[] data;

    @Column(name = "content_type", nullable = false, length = 50)
    private String contentType;

    /**
     * Создает пустую запись о фото инвентаря. Номер единицы, данные картинки и тип содержимого задает служба фото
     * перед сохранением.
     */
    public ItemPhoto() {
    }

    /**
     * Возвращает идентификатор единицы инвентаря, к которой относится фото. Он же служит первичным ключом записи,
     * поэтому у единицы может быть только одно фото.
     *
     * @return идентификатор единицы инвентаря; null у несохраненной записи
     */
    public Long getItemId() {
        return itemId;
    }

    /**
     * Задает единицу инвентаря, к которой относится фото. Значение служит первичным ключом записи.
     *
     * @param itemId идентификатор единицы инвентаря
     */
    public void setItemId(Long itemId) {
        this.itemId = itemId;
    }

    /**
     * Возвращает байты картинки в формате JPEG. Сохраненные службой фото картинки уменьшены до 900 пикселей по
     * большей стороне.
     *
     * @return байты картинки или null, если данные не заданы
     */
    public byte[] getData() {
        return data;
    }

    /**
     * Задает байты картинки.
     *
     * @param data байты картинки в формате JPEG
     */
    public void setData(byte[] data) {
        this.data = data;
    }

    /**
     * Возвращает тип содержимого картинки, который отправляется браузеру вместе с фото. Сохраненные службой фото
     * картинки всегда имеют тип image/jpeg.
     *
     * @return тип содержимого, например image/jpeg; null, если тип не задан
     */
    public String getContentType() {
        return contentType;
    }

    /**
     * Задает тип содержимого картинки.
     *
     * @param contentType тип содержимого, например image/jpeg, до 50 символов
     */
    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

}
