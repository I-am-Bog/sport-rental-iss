package com.sportrental.exception;

import org.springframework.security.core.AuthenticationException;

/**
 * Вход временно закрыт: с этого логина было слишком много неудачных попыток.
 * Бросается службой загрузки учетной записи до проверки пароля, обработчик ошибки входа
 * показывает на странице входа, когда можно повторить.
 */
public class LoginBlockedException extends AuthenticationException {

    /**
     * Создает исключение с текстом о временной блокировке входа.
     *
     * @param message текст для страницы входа
     */
    public LoginBlockedException(String message) {
        super(message);
    }

}
