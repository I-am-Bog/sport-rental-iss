package com.sportrental.service;

import com.sportrental.exception.LoginBlockedException;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка загрузки учетной записи при входе: блокировка логина до проверки пароля,
 * поиск без учета регистра и передача роли и блокировки в Spring Security.
 */
@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    private static final String HASH = "$2a$10$hash";

    @Mock private UserRepository userRepository;
    @Mock private LoginAttemptService loginAttempts;

    private CustomUserDetailsService service;

    private User admin;

    /**
     * Создает проверяемую службу загрузки учетных записей с заглушками хранилища и защиты от подбора пароля, а также
     * готовит учетную запись администратора с заданным хешем пароля.
     */
    @BeforeEach
    void setUp() {
        service = new CustomUserDetailsService(userRepository, loginAttempts);
        admin = user(1L, "admin", role(Role.ADMIN), null);
        admin.setPasswordHash(HASH);
    }

    /** Заблокированный логин отклоняется до чтения учетной записи. */
    @Test
    @DisplayName("заблокированный логин отклоняется до чтения учетной записи")
    void blocked() {
        when(loginAttempts.isBlocked("admin")).thenReturn(true);
        LoginBlockedException ex = assertThrows(LoginBlockedException.class,
                () -> service.loadUserByUsername(" ADMIN "));
        assertEquals("Слишком много неудачных попыток входа. Повторите позже.", ex.getMessage());
        verify(userRepository, never()).findByLogin(any());
    }

    /** Неизвестный логин не найден. */
    @Test
    @DisplayName("неизвестный логин не найден")
    void unknown() {
        UsernameNotFoundException ex = assertThrows(UsernameNotFoundException.class,
                () -> service.loadUserByUsername("nobody"));
        assertEquals("Учетная запись не найдена", ex.getMessage());
    }

    /** Учетная запись находится в любом регистре и получает роль. */
    @Test
    @DisplayName("учетная запись находится в любом регистре и получает роль")
    void found() {
        when(userRepository.findByLogin("admin")).thenReturn(Optional.of(admin));

        UserDetails details = service.loadUserByUsername(" Admin ");

        assertEquals("admin", details.getUsername());
        assertEquals(HASH, details.getPassword());
        assertTrue(details.isEnabled());
        assertTrue(details.isAccountNonExpired());
        assertTrue(details.isAccountNonLocked());
        assertTrue(details.isCredentialsNonExpired());
        assertEquals(1, details.getAuthorities().size());
        assertEquals("ROLE_ADMIN",
                details.getAuthorities().stream().map(GrantedAuthority::getAuthority).findFirst().orElse(""));
    }

    /** Заблокированная администратором запись передается как недоступная. */
    @Test
    @DisplayName("заблокированная администратором запись передается как недоступная")
    void disabled() {
        admin.setEnabled(false);
        when(userRepository.findByLogin("admin")).thenReturn(Optional.of(admin));

        UserDetails details = service.loadUserByUsername("admin");
        assertFalse(details.isEnabled());
    }

    /** Пустой логин ищется как пустая строка и не находится. */
    @Test
    @DisplayName("пустой логин ищется как пустая строка и не находится")
    void emptyLogin() {
        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername(null));
        verify(loginAttempts).isBlocked("");
        verify(userRepository).findByLogin("");
    }

}
