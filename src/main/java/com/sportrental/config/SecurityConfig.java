package com.sportrental.config;

import com.sportrental.exception.LoginBlockedException;
import com.sportrental.model.Role;
import com.sportrental.repository.UserRepository;
import com.sportrental.service.LoginAttemptService;
import com.sportrental.service.UserService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

import java.nio.charset.StandardCharsets;

/**
 * Настройки безопасности: правила доступа к адресам по ролям, кодировщик паролей,
 * страницы входа и выхода, защита от подбора пароля. Правила адресов дополняются
 * проверкой роли в методах сервисов, поэтому защита не зависит только от адресов.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /** Создает класс настроек безопасности. */
    public SecurityConfig() {
    }

    /**
     * Пароли хранятся в виде хеша BCrypt. Алгоритм принимает пароль не длиннее 72 байт,
     * поэтому более длинный пароль сразу считается неверным, а не приводит к ошибке.
     *
     * @return кодировщик BCrypt, который не принимает пароль длиннее 72 байт
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder() {
            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                if (rawPassword == null
                        || rawPassword.toString().getBytes(StandardCharsets.UTF_8).length > UserService.MAX_PASSWORD_BYTES) {
                    return false;
                }
                return super.matches(rawPassword, encodedPassword);
            }
        };
    }

    /**
     * Проверка входа отдельным компонентом не описана: учетные записи загружает
     * CustomUserDetailsService, и Spring Security сам собирает проверку пароля,
     * когда в приложении есть по одному компоненту UserDetailsService и PasswordEncoder.
     *
     * @param http строитель настроек безопасности, в который записываются правила
     * @param userRepository хранилище учетных записей: по нему обработчик ошибки входа узнает, заблокирована ли
     *          учетная запись
     * @param passwordEncoder кодировщик паролей, им сверяется пароль заблокированной учетной записи
     * @param loginAttempts служба подсчета неудачных попыток входа
     * @return готовая цепочка фильтров безопасности
     * @throws Exception ошибка при сборке настроек, тогда приложение не запускается
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   UserRepository userRepository,
                                                   PasswordEncoder passwordEncoder,
                                                   LoginAttemptService loginAttempts) throws Exception {
        http
                .authorizeHttpRequests(access -> access
                        // внутренние переходы: страница ошибки и перенаправление на страницу 403
                        .dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.ERROR).permitAll()
                        // открыты всем: вход, регистрация, страница об авторе, стили и библиотеки
                        .requestMatchers("/login", "/register", "/about", "/css/**", "/js/**",
                                "/webjars/**", "/error", "/error/**").permitAll()
                        // история своих аренд и свои данные видит только клиент
                        .requestMatchers("/rentals/my").hasRole(Role.CLIENT)
                        // бронь от своего имени создает только клиент: у сотрудника нет карточки клиента,
                        // бронь на будущее время он оформляет в форме выдачи
                        .requestMatchers("/rentals/book").hasRole(Role.CLIENT)
                        // менять и отменять брони могут клиент (только свои) и сотрудник
                        .requestMatchers("/rentals/*/edit", "/rentals/*/delete")
                        .hasAnyRole(Role.CLIENT, Role.STAFF)
                        // оформить аренду от имени пункта может только сотрудник
                        .requestMatchers(HttpMethod.POST, "/rentals").hasRole(Role.STAFF)
                        // все аренды видят сотрудник и администратор
                        .requestMatchers("/rentals").hasAnyRole(Role.STAFF, Role.ADMIN)
                        // выдача и прием инвентаря
                        .requestMatchers("/rentals/new", "/rentals/*/issue", "/rentals/*/return")
                        .hasRole(Role.STAFF)
                        // ведение каталога, тарифов и базы клиентов
                        .requestMatchers("/inventory/new", "/inventory/*/edit", "/inventory/*/delete",
                                "/customers/**", "/tariffs/**").hasRole(Role.STAFF)
                        // управление пользователями
                        .requestMatchers("/admin/**").hasRole(Role.ADMIN)
                        // статистика: сотруднику доступна частично, администратору полностью
                        .requestMatchers("/statistics").hasAnyRole(Role.STAFF, Role.ADMIN)
                        // все остальные страницы (каталог, фото инвентаря, вид каталога) требуют входа
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .successHandler(loginSuccessHandler(loginAttempts))
                        .failureHandler(loginFailureHandler(userRepository, passwordEncoder, loginAttempts))
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout")
                        .deleteCookies("JSESSIONID")
                        .permitAll())
                .exceptionHandling(exceptions -> exceptions
                        // отказ в доступе показывается страницей 403 с понятным текстом: запрос
                        // передается в ErrorPageController, который выбирает шаблон error/403
                        .accessDeniedHandler((request, response, exception) ->
                                request.getRequestDispatcher("/error/403").forward(request, response)));
        return http.build();
    }

    /**
     * Успешный вход сбрасывает счетчик неудачных попыток и открывает страницу, с которой пришли.
     *
     * @param loginAttempts служба подсчета неудачных попыток входа, в ней сбрасывается счетчик неудач логина
     * @return обработчик успешного входа
     */
    private AuthenticationSuccessHandler loginSuccessHandler(LoginAttemptService loginAttempts) {
        SavedRequestAwareAuthenticationSuccessHandler handler = new SavedRequestAwareAuthenticationSuccessHandler();
        handler.setDefaultTargetUrl("/");
        return (request, response, authentication) -> {
            loginAttempts.succeeded(authentication.getName());
            handler.onAuthenticationSuccess(request, response, authentication);
        };
    }

    /**
     * После неудачного входа страница входа открывается с сообщением. Для неверной пары
     * логин и пароль текст всегда одинаковый, чтобы по нему нельзя было узнать, существует
     * ли учетная запись. Сообщение о блокировке учетной записи показывается только тому,
     * кто ввел правильный пароль заблокированной учетной записи. Каждая неудача, кроме
     * заблокированного логина, учитывается службой подсчета попыток: после заданного числа
     * неудач подряд вход с этим логином временно закрывается.
     *
     * @param userRepository хранилище учетных записей: по нему обработчик узнает, заблокирована ли учетная запись
     * @param passwordEncoder кодировщик паролей, им сверяется пароль заблокированной учетной записи
     * @param loginAttempts служба подсчета неудачных попыток входа
     * @return обработчик неудачного входа
     */
    private AuthenticationFailureHandler loginFailureHandler(UserRepository userRepository,
                                                             PasswordEncoder passwordEncoder,
                                                             LoginAttemptService loginAttempts) {
        return (request, response, exception) -> {
            // исключение службы загрузки учетной записи приходит обернутым, нужен его первопричина
            Throwable cause = exception instanceof InternalAuthenticationServiceException && exception.getCause() != null
                    ? exception.getCause() : exception;
            String login = UserService.normalizeLogin(request.getParameter("username"));
            String password = request.getParameter("password");
            String target;
            if (cause instanceof LoginBlockedException) {
                target = "attempts=" + loginAttempts.minutesLeft(login);
            } else {
                loginAttempts.failed(login);
                boolean blocked = false;
                if (!login.isEmpty() && password != null) {
                    blocked = userRepository.findByLogin(login)
                            .filter(user -> !user.isEnabled())
                            .map(user -> passwordEncoder.matches(password, user.getPasswordHash()))
                            .orElse(false);
                }
                target = blocked ? "blocked"
                        : loginAttempts.isBlocked(login) ? "attempts=" + loginAttempts.minutesLeft(login) : "error";
            }
            response.sendRedirect(request.getContextPath() + "/login?" + target);
        };
    }

}
