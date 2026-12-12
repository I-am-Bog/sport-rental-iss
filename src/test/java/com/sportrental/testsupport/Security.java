package com.sportrental.testsupport;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

/**
 * Вход в систему для тестов без веб-запроса: роль записывается прямо в контекст безопасности,
 * поэтому проверки @PreAuthorize в методах сервисов срабатывают так же, как в приложении.
 */
public final class Security {

    /**
     * Закрытый конструктор: вход в систему и выход из нее реализованы статическими методами, экземпляры класса не
     * создаются.
     */
    private Security() {
    }

    /**
     * Открывает сеанс от имени пользователя с указанными ролями (CLIENT, STAFF, ADMIN).
     *
     * @param login логин, который записывается в учетные данные сеанса
     * @param roles имена ролей; каждая получает приставку ROLE_
     */
    public static void login(String login, String... roles) {
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(login, "password", authorities));
    }

    /** Закрывает сеанс: после вызова нет ни одного вошедшего пользователя. */
    public static void logout() {
        SecurityContextHolder.clearContext();
    }

}
