package com.sportrental.exception;

/**
 * Единицу инвентаря нельзя арендовать: на выбранный срок ее уже занимает другая
 * активная или забронированная аренда либо она находится в ремонте или списана.
 * Бросается RentalService, обработчик показывает страницу с пояснением.
 */
public class ItemNotAvailableException extends RuntimeException {

    /**
     * Создает исключение с пояснением, почему единицу инвентаря нельзя арендовать.
     *
     * @param message текст для пользователя, который покажет обработчик ошибок
     */
    public ItemNotAvailableException(String message) {
        super(message);
    }

}
