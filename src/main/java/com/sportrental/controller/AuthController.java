package com.sportrental.controller;

import com.sportrental.service.UserService;
import com.sportrental.validation.LettersOnly;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.security.Principal;

/**
 * Вход и регистрация. Сам вход проверяет Spring Security по правилам из SecurityConfig,
 * поэтому страница входа только открывается этим контроллером.
 */
@Controller
public class AuthController {

    private final UserService userService;

    /**
     * Создает контроллер страниц входа и регистрации.
     *
     * @param userService служба учетных записей: ею проверяется, занят ли логин, и сохраняется новый клиент
     */
    public AuthController(UserService userService) {
        this.userService = userService;
    }

    /**
     * Страница входа. Параметр attempts — число минут, на которое закрыт вход после неудачных попыток.
     *
     * @param attempts число минут блокировки входа из адреса страницы; в модель попадает, только если записано
     *          одной-тремя цифрами
     * @param principal вошедший пользователь, которого вместо страницы входа отправляют на главную, или null у гостя
     * @param model модель, в которую добавляется число минут блокировки входа, если оно задано
     * @return имя шаблона login — страница входа, а для уже вошедшего пользователя перенаправление на главную
     *          страницу
     */
    @GetMapping("/login")
    public String login(@RequestParam(name = "attempts", required = false) String attempts,
                        Principal principal,
                        Model model) {
        // уже вошедшего пользователя нет смысла показывать формой входа
        if (principal != null) {
            return "redirect:/";
        }
        model.addAttribute("attempts", attempts != null && attempts.matches("\\d{1,3}") ? attempts : null);
        return "login";
    }

    /**
     * Открывает страницу регистрации по адресу {@code /register} (GET); она доступна всем, включая гостей. Уже
     * вошедший пользователь направляется на главную страницу.
     *
     * @param principal вошедший пользователь, которого нужно отправить на главную страницу, или null у гостя
     * @param model модель, в которую добавляется пустая форма регистрации с именем form
     * @return имя шаблона register — страница регистрации, а для вошедшего пользователя перенаправление на главную
     *          страницу
     */
    @GetMapping("/register")
    public String registerForm(Principal principal, Model model) {
        if (principal != null) {
            return "redirect:/";
        }
        model.addAttribute("form", new RegistrationForm());
        return "register";
    }

    /**
     * Создает учетную запись нового клиента по данным формы, отправленной на {@code /register} (POST); адрес открыт
     * всем, включая гостей. Кроме проверки полей формы метод сверяет пароли, ограничивает размер пароля в байтах и
     * проверяет, свободен ли логин: при любой ошибке форма показывается снова с сообщениями под полями. После
     * успешной регистрации открывается страница входа с сообщением о регистрации.
     *
     * @param form данные формы регистрации: ФИО, телефон, почта, логин и пароль с подтверждением
     * @param result результаты проверки полей формы; в них добавляются ошибки несовпадения паролей, длины пароля в
     *          байтах и занятого логина
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об успешной регистрации
     * @return имя шаблона register при ошибке заполнения, иначе перенаправление на страницу входа
     */
    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("form") RegistrationForm form,
                           BindingResult result,
                           RedirectAttributes redirectAttributes) {
        if (form.getPassword() != null && !form.getPassword().isBlank()
                && !form.getPassword().equals(form.getConfirm())) {
            result.rejectValue("confirm", "register.confirm", "Пароли не совпадают");
        }
        if (form.getPassword() != null && form.getPassword().length() >= UserService.MIN_PASSWORD_LENGTH
                && form.getPassword().getBytes(StandardCharsets.UTF_8).length > UserService.MAX_PASSWORD_BYTES) {
            result.rejectValue("password", "register.password.bytes",
                    "Пароль длиннее " + UserService.MAX_PASSWORD_BYTES + " байт: сократите его");
        }
        if (form.getLogin() != null && !form.getLogin().isBlank() && userService.loginTaken(form.getLogin())) {
            result.rejectValue("login", "register.login.taken", "Этот логин уже занят");
        }
        if (result.hasErrors()) {
            return "register";
        }
        userService.register(form.getLogin(), form.getPassword(), form.getFullName(), form.getPhone(), form.getEmail());
        redirectAttributes.addFlashAttribute("success",
                "Регистрация завершена. Войдите в систему с логином " + UserService.normalizeLogin(form.getLogin())
                        + " и вашим паролем.");
        return "redirect:/login";
    }

    /** Данные формы регистрации: новый клиент заполняет карточку и учетную запись сразу. */
    public static class RegistrationForm {

        @NotBlank(message = "Введите фамилию, имя и отчество")
        @Size(max = 100, message = "ФИО не длиннее 100 символов")
        @LettersOnly(message = "В ФИО можно вводить только буквы, пробелы и дефис")
        private String fullName = "";

        @NotBlank(message = "Введите телефон")
        @Pattern(regexp = "\\+?[0-9\\s\\-()]{5,20}",
                message = "Телефон из цифр, может начинаться со знака +, например +7 900 123-45-67")
        private String phone = "";

        @Email(message = "Неверный адрес электронной почты")
        @Size(max = 100, message = "Адрес почты не длиннее 100 символов")
        private String email = "";

        @NotBlank(message = "Придумайте логин")
        @Size(min = 3, max = 50, message = "Логин от 3 до 50 символов")
        @Pattern(regexp = "[A-Za-z0-9._-]+",
                message = "Логин из латинских букв, цифр, точки, подчеркивания и дефиса")
        private String login = "";

        @NotBlank(message = "Придумайте пароль")
        @Size(min = UserService.MIN_PASSWORD_LENGTH, max = 200,
                message = "Пароль не короче {min} символов")
        private String password = "";

        @NotBlank(message = "Повторите пароль")
        private String confirm = "";

        /** Создает пустую форму регистрации: все текстовые поля равны пустой строке. */
        public RegistrationForm() {
        }

        /**
         * Возвращает ФИО, которое попадает в карточку нового клиента.
         *
         * @return фамилия, имя и отчество — обязательное поле из букв, пробелов и дефисов не длиннее 100 символов
         */
        public String getFullName() {
            return fullName;
        }

        /**
         * Задает ФИО, которое попадает в карточку нового клиента.
         *
         * @param fullName фамилия, имя и отчество — обязательное поле из букв, пробелов и дефисов не длиннее 100
         *          символов
         */
        public void setFullName(String fullName) {
            this.fullName = fullName;
        }

        /**
         * Возвращает телефон нового клиента.
         *
         * @return телефон — обязательное поле из 5–20 цифр, пробелов, дефисов и скобок, может начинаться со знака
         *          плюс
         */
        public String getPhone() {
            return phone;
        }

        /**
         * Задает телефон нового клиента.
         *
         * @param phone телефон — обязательное поле из 5–20 цифр, пробелов, дефисов и скобок, может начинаться со
         *          знака плюс
         */
        public void setPhone(String phone) {
            this.phone = phone;
        }

        /**
         * Возвращает адрес электронной почты нового клиента.
         *
         * @return адрес электронной почты — необязательное поле правильного формата не длиннее 100 символов; пустая
         *          строка, если почта не заполнена
         */
        public String getEmail() {
            return email;
        }

        /**
         * Задает адрес электронной почты нового клиента.
         *
         * @param email адрес электронной почты — необязательное поле правильного формата не длиннее 100 символов
         */
        public void setEmail(String email) {
            this.email = email;
        }

        /**
         * Возвращает логин, под которым новый клиент будет входить в систему.
         *
         * @return логин — обязательное поле от 3 до 50 символов из латинских букв, цифр, точки, подчеркивания и
         *          дефиса
         */
        public String getLogin() {
            return login;
        }

        /**
         * Задает логин для учетной записи нового клиента.
         *
         * @param login логин — обязательное поле от 3 до 50 символов из латинских букв, цифр, точки, подчеркивания и
         *          дефиса
         */
        public void setLogin(String login) {
            this.login = login;
        }

        /**
         * Возвращает пароль для новой учетной записи.
         *
         * @return пароль — обязательное поле от 8 до 200 символов и не длиннее 72 байт
         */
        public String getPassword() {
            return password;
        }

        /**
         * Задает пароль для новой учетной записи.
         *
         * @param password пароль — обязательное поле от 8 до 200 символов и не длиннее 72 байт
         */
        public void setPassword(String password) {
            this.password = password;
        }

        /**
         * Возвращает повтор пароля, который сверяется с паролем при отправке формы.
         *
         * @return повтор пароля — обязательное поле, должно совпадать с паролем
         */
        public String getConfirm() {
            return confirm;
        }

        /**
         * Задает повтор пароля.
         *
         * @param confirm повтор пароля — обязательное поле, должно совпадать с паролем
         */
        public void setConfirm(String confirm) {
            this.confirm = confirm;
        }

    }

}
