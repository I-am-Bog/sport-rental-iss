package com.sportrental.exception;

/**
 * Запись с указанным ключом отсутствует в базе, например открыт адрес
 * страницы несуществующей единицы инвентаря. Обработчик ошибок показывает страницу 404.
 */
public class ResourceNotFoundException extends RuntimeException {

    /**
     * Создает исключение с текстом, какая запись не найдена.
     *
     * @param message текст для страницы 404
     */
    public ResourceNotFoundException(String message) {
        super(message);
    }

}
