package com.sportrental.exception;

/**
 * Действие нарушает правило предметной области и не выполнено, например
 * регистрация с занятым логином, удаление записи, на которую ссылаются другие,
 * изменение уже выданной аренды. Текст исключения предназначен для показа пользователю.
 */
public class OperationNotAllowedException extends RuntimeException {

    /**
     * Создает исключение с текстом нарушенного правила.
     *
     * @param message текст для пользователя, который покажет обработчик ошибок
     */
    public OperationNotAllowedException(String message) {
        super(message);
    }

}
