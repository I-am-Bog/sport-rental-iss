package com.sportrental.service;

import com.sportrental.exception.LoginBlockedException;
import com.sportrental.model.User;
import com.sportrental.repository.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Загружает учетную запись из базы для проверки входа. Spring Security вызывает этот класс
 * после отправки формы входа, а затем кодировщик сравнивает введенный пароль с хешем.
 * Логин сравнивается без учета регистра: введенное значение приводится к нижнему регистру,
 * в котором логины хранятся. Пароль в открытом виде нигде не хранится и не читается.
 *
 * <p>Если с логина было слишком много неудачных попыток, вход закрывается до проверки пароля.</p>
 */
@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    private final LoginAttemptService loginAttempts;

    /**
     * Создает службу загрузки учетной записи для проверки входа.
     *
     * @param userRepository хранилище учетных записей, из него читается учетная запись по логину
     * @param loginAttempts служба подсчета неудачных попыток входа: по ней проверяется, не закрыт ли вход с логина
     */
    public CustomUserDetailsService(UserRepository userRepository, LoginAttemptService loginAttempts) {
        this.userRepository = userRepository;
        this.loginAttempts = loginAttempts;
    }

    @Override
    public UserDetails loadUserByUsername(String login) throws UsernameNotFoundException {
        String sought = UserService.normalizeLogin(login);
        if (loginAttempts.isBlocked(sought)) {
            throw new LoginBlockedException("Слишком много неудачных попыток входа. Повторите позже.");
        }
        User user = userRepository.findByLogin(sought)
                .orElseThrow(() -> new UsernameNotFoundException("Учетная запись не найдена"));
        return org.springframework.security.core.userdetails.User.withUsername(user.getLogin())
                .password(user.getPasswordHash())
                .disabled(!user.isEnabled())
                .authorities(new SimpleGrantedAuthority(user.getRole().getAuthority()))
                .build();
    }

}
