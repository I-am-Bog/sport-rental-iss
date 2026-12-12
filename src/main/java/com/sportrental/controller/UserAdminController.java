package com.sportrental.controller;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.service.ListParams;
import com.sportrental.service.UserService;
import com.sportrental.validation.LettersOnly;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;

/**
 * Управление пользователями: таблица с поиском и сортировкой, создание, правка, смена роли,
 * блокировка и удаление. Доступно только администратору. Учетной записи клиента соответствует
 * карточка клиента, сотруднику и администратору — их ФИО.
 */
@Controller
public class UserAdminController {

    /** Сообщение после любого изменения данных: одно и то же на всех страницах системы. */
    private static final String SAVED = "Изменения сохранены";

    /** Разрешенные столбцы сортировки: ключ из адреса и путь в запросе JPQL. */
    private static final Map<String, String> SORTS = Map.of(
            "login", "u.login",
            "role", "r.name",
            // у клиента выводится ФИО из карточки, у сотрудника и администратора — записанное ФИО
            "customer", "coalesce(c.fullName, u.fullName)",
            "enabled", "u.enabled");

    private final UserService userService;

    /**
     * Создает контроллер страниц управления пользователями.
     *
     * @param userService служба учетных записей: поиск, создание, правка, смена роли, блокировка и удаление
     */
    public UserAdminController(UserService userService) {
        this.userService = userService;
    }

    /**
     * Открывает таблицу пользователей по адресу {@code /admin/users} (GET); страница доступна только администратору.
     * Список можно искать по логику и ФИО, фильтровать по роли и блокировке, сортировать по столбцам и листать по 10
     * записей.
     *
     * @param search текст поиска по логину, ФИО клиента и сотрудника; без параметра выводятся все учетные записи
     * @param role идентификатор роли для фильтра или null для всех ролей
     * @param enabled фильтр по блокировке: true — только активные записи, false — только заблокированные, null — все
     * @param sort ключ столбца сортировки (login, role, customer или enabled); неизвестное значение заменяется
     *          столбцом логина
     * @param dir направление сортировки asc или desc, по умолчанию asc
     * @param page номер страницы, отсчитываемый с нуля
     * @param model модель, в которую добавляются страница пользователей, списки ролей и клиентов, фильтры и ссылки
     *          сортировки
     * @return имя шаблона admin/users — таблица пользователей
     */
    @GetMapping("/admin/users")
    public String list(@RequestParam(required = false) String search,
                       @RequestParam(required = false) Long role,
                       @RequestParam(required = false) Boolean enabled,
                       @RequestParam(defaultValue = "login") String sort,
                       @RequestParam(defaultValue = "asc") String dir,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        Page<User> users = userService.search(search, role, enabled,
                ListParams.pageable(page, sort, dir, "login", SORTS));
        model.addAttribute("users", users);
        model.addAttribute("roles", userService.roles());
        model.addAttribute("customers", userService.customers());
        model.addAttribute("search", search);
        model.addAttribute("role", role);
        model.addAttribute("enabled", enabled);
        model.addAttribute("links", new ListParams.TableLinks("/admin/users",
                ListParams.filters("search", search, "role", role, "enabled", enabled),
                ListParams.sortKey(sort, "login", SORTS), ListParams.direction(dir)));
        return "admin/users";
    }

    /**
     * Открывает форму новой учетной записи по адресу {@code /admin/users/new} (GET); страница доступна только
     * администратору. Таблица пользователей и форма используют один шаблон: пока открыта форма, таблица не выводится.
     *
     * @param principal вошедший администратор, которому открывается форма
     * @param model модель, в которую добавляются пустая форма с именем form, списки ролей и клиентов
     * @return имя шаблона admin/users — форма нового пользователя
     */
    @GetMapping("/admin/users/new")
    public String createForm(Principal principal, Model model) {
        return formPage(new UserForm(), null, principal, model);
    }

    /**
     * Создает учетную запись по данным формы, отправленной на {@code /admin/users/new} (POST); действие доступно
     * только администратору. Кроме проверки полей формы метод сверяет пароль, ФИО сотрудника и карточку клиента; при
     * ошибке форма показывается снова с сообщениями, после успеха открывается таблица пользователей с сообщением
     * «Пользователь создан».
     *
     * @param form данные формы пользователя: логин, пароль, роль, карточка клиента и ФИО
     * @param result результаты проверки полей формы; в них добавляются ошибки пароля, ФИО и карточки клиента
     * @param principal вошедший администратор, создающий учетную запись
     * @param model модель, в которую добавляются форма, списки ролей и клиентов, если форма показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о создании пользователя
     * @return имя шаблона admin/users при ошибке заполнения или занятом логине, иначе перенаправление на {@code
     *          /admin/users}
     */
    @PostMapping("/admin/users/new")
    public String create(@Valid @ModelAttribute("form") UserForm form,
                         BindingResult result,
                         Principal principal,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (result.hasErrors() || !passwordAccepted(form, true, result)
                || !nameAccepted(form, result) || !customerAccepted(form, result)) {
            return formPage(form, null, principal, model);
        }
        try {
            userService.create(form.getLogin(), form.getPassword(), form.getRoleName(),
                    form.getCustomerId(), form.getFullName());
        } catch (OperationNotAllowedException ex) {
            result.rejectValue("login", "user.login", ex.getMessage());
            return formPage(form, null, principal, model);
        }
        redirectAttributes.addFlashAttribute("success", "Пользователь создан");
        return "redirect:/admin/users";
    }

    /**
     * Открывает форму с данными учетной записи по адресу {@code /admin/users/{id}/edit} (GET); страница доступна
     * только администратору, в собственной записи администратора поле роли недоступно. Если пользователя с таким
     * номером нет, общий обработчик ошибок показывает страницу 404.
     *
     * @param id идентификатор пользователя из адреса
     * @param principal вошедший администратор: по его логину определяется, открыта ли собственная запись
     * @param model модель, в которую добавляются форма с данными пользователя, идентификатор записи, признак
     *          собственной записи и списки ролей и клиентов
     * @return имя шаблона admin/users — форма изменения пользователя
     */
    @GetMapping("/admin/users/{id}/edit")
    public String editForm(@PathVariable Long id, Principal principal, Model model) {
        User user = userService.get(id);
        UserForm form = new UserForm();
        form.setLogin(user.getLogin());
        form.setRoleName(user.getRole().getName());
        form.setCustomerId(user.getCustomer() == null ? null : user.getCustomer().getId());
        form.setFullName(user.getFullName() == null ? "" : user.getFullName());
        return formPage(form, id, principal, model);
    }

    /**
     * Сохраняет данные учетной записи (роль, карточку клиента или ФИО, новый пароль) по форме, отправленной на {@code
     * /admin/users/{id}/edit} (POST); действие доступно только администратору. Пароль меняется, только если поле
     * заполнено. При ошибке заполнения или запрете правила, например смены собственной роли, форма показывается снова
     * с сообщением, после успеха открывается таблица пользователей, а сообщение «Изменения сохранены» выводится,
     * только если данные изменились.
     *
     * @param id идентификатор изменяемого пользователя из адреса
     * @param form данные формы пользователя: логин, пароль, роль, карточка клиента и ФИО
     * @param result результаты проверки полей формы; в них добавляются ошибки пароля, ФИО, карточки клиента и отказа
     *          сервиса
     * @param principal вошедший администратор, меняющий учетную запись; свою роль ему менять нельзя
     * @param model модель, в которую добавляются форма, списки ролей и клиентов и признак собственной записи, если
     *          форма показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о сохранении, если данные
     *          изменились
     * @return имя шаблона admin/users при ошибке или запрете, иначе перенаправление на {@code /admin/users}
     */
    @PostMapping("/admin/users/{id}/edit")
    public String edit(@PathVariable Long id,
                       @Valid @ModelAttribute("form") UserForm form,
                       BindingResult result,
                       Principal principal,
                       Model model,
                       RedirectAttributes redirectAttributes) {
        if (result.hasErrors() || !passwordAccepted(form, false, result)
                || !nameAccepted(form, result) || !customerAccepted(form, result)) {
            return formPage(form, id, principal, model);
        }
        String newPassword = form.getPassword().isBlank() ? null : form.getPassword();
        boolean changed;
        try {
            changed = userService.update(id, form.getRoleName(), form.getCustomerId(), form.getFullName(),
                    newPassword, principal.getName());
        } catch (OperationNotAllowedException ex) {
            result.reject("user.refused", ex.getMessage());
            return formPage(form, id, principal, model);
        }
        // сообщение показывается, только если хотя бы одно поле действительно изменилось
        if (changed) {
            redirectAttributes.addFlashAttribute("success", SAVED);
        }
        return "redirect:/admin/users";
    }

    /**
     * Меняет роль учетной записи по запросу на {@code /admin/users/{id}/role} (POST); действие доступно только
     * администратору, свою роль ему менять нельзя. При запрете открывается таблица пользователей с сообщением об
     * ошибке; после смены роли — та же таблица, а сообщение «Изменения сохранены» выводится, только если роль
     * изменилась.
     *
     * @param id идентификатор пользователя из адреса
     * @param roleName название новой роли латиницей: CLIENT, STAFF или ADMIN
     * @param principal вошедший администратор: по его логину определяется, собственная ли это запись
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о смене роли или об отказе
     * @return перенаправление на {@code /admin/users} — таблицу пользователей
     */
    @PostMapping("/admin/users/{id}/role")
    public String changeRole(@PathVariable Long id,
                             @RequestParam String roleName,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        try {
            if (userService.changeRole(id, roleName, principal.getName())) {
                redirectAttributes.addFlashAttribute("success", SAVED);
            }
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    /**
     * Блокировка и разблокировка: заблокированный пользователь не может войти в систему.
     *
     * @param id идентификатор пользователя из адреса {@code /admin/users/{id}/enabled}
     * @param enabled новое состояние учетной записи: true включает ее, false блокирует
     * @param principal вошедший администратор: по его логину определяется, собственная ли это запись
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о сохранении или об отказе
     * @return перенаправление на {@code /admin/users} — таблицу пользователей
     */
    @PostMapping("/admin/users/{id}/enabled")
    public String setEnabled(@PathVariable Long id,
                             @RequestParam("value") boolean enabled,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        try {
            userService.setEnabled(id, enabled, principal.getName());
            redirectAttributes.addFlashAttribute("success", SAVED);
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    /**
     * Удаляет учетную запись по запросу на {@code /admin/users/{id}/delete} (POST); действие доступно только
     * администратору. Свою запись и запись сотрудника, который оформлял аренды, удалить нельзя: в этих случаях
     * открывается таблица пользователей с сообщением об ошибке, иначе — с сообщением об удалении.
     *
     * @param id идентификатор удаляемого пользователя из адреса
     * @param principal вошедший администратор: по его логину определяется, собственная ли это запись
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об удалении или об отказе
     * @return перенаправление на {@code /admin/users} — таблицу пользователей
     */
    @PostMapping("/admin/users/{id}/delete")
    public String delete(@PathVariable Long id,
                         Principal principal,
                         RedirectAttributes redirectAttributes) {
        try {
            userService.delete(id, principal.getName());
            redirectAttributes.addFlashAttribute("success", "Пользователь удален");
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    /**
     * Заполняет страницу формы пользователя: форма, идентификатор записи, списки ролей и клиентов и признак
     * собственной записи администратора, у которой роль менять нельзя.
     *
     * @param form данные формы пользователя
     * @param id идентификатор учетной записи; null для новой записи
     * @param principal вошедший администратор: его логин сравнивается с логином записи
     * @param model модель, в которую добавляются форма, идентификатор записи, признак собственной записи, роли и
     *          клиенты
     * @return имя шаблона admin/users — страница управления пользователями
     */
    private String formPage(UserForm form, Long id, Principal principal, Model model) {
        model.addAttribute("form", form);
        model.addAttribute("userId", id);
        // собственную запись администратор правит с ограничением: роль у нее менять нельзя
        boolean own = id != null && userService.get(id).getLogin().equals(UserService.normalizeLogin(principal.getName()));
        model.addAttribute("ownAccount", own);
        model.addAttribute("roles", userService.roles());
        model.addAttribute("customers", userService.customers());
        return "admin/users";
    }

    /**
     * Пароль обязателен при создании. При правке пустое поле означает «не менять пароль»,
     * иначе действуют те же ограничения, что и при регистрации.
     *
     * @param form форма с проверяемым паролем
     * @param required true при создании записи, когда пароль обязателен; false при правке, когда пустой пароль
     *          допустим
     * @param result результаты проверки полей формы; в них добавляется ошибка пароля
     * @return true, если пароль принят; false, если пароль не прошел проверку, тогда ошибка добавлена в result
     */
    private static boolean passwordAccepted(UserForm form, boolean required, BindingResult result) {
        String password = form.getPassword();
        if (password.isBlank()) {
            if (required) {
                result.rejectValue("password", "user.password",
                        "Пароль должен быть не короче " + UserService.MIN_PASSWORD_LENGTH + " символов");
                return false;
            }
            return true;
        }
        if (password.length() < UserService.MIN_PASSWORD_LENGTH) {
            result.rejectValue("password", "user.password",
                    "Пароль должен быть не короче " + UserService.MIN_PASSWORD_LENGTH + " символов");
            return false;
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > UserService.MAX_PASSWORD_BYTES) {
            result.rejectValue("password", "user.password.bytes",
                    "Пароль не должен быть длиннее " + UserService.MAX_PASSWORD_BYTES
                            + " байт в кодировке UTF-8 (кириллица занимает два байта на символ)");
            return false;
        }
        return true;
    }

    /**
     * ФИО обязательно сотруднику и администратору; клиенту вместо него служит карточка клиента.
     *
     * @param form форма с ролью и ФИО
     * @param result результаты проверки полей формы; в них добавляется ошибка ФИО
     * @return true, если ФИО заполнено или роль клиент; false, если ФИО пустое, тогда ошибка добавлена в result
     */
    private static boolean nameAccepted(UserForm form, BindingResult result) {
        if (Role.CLIENT.equals(form.getRoleName()) || !form.getFullName().isBlank()) {
            return true;
        }
        result.rejectValue("fullName", "user.fullName", "Введите ФИО сотрудника или администратора");
        return false;
    }

    /**
     * Учетной записи клиента нужна карточка клиента: без нее он не сможет бронировать.
     *
     * @param form форма с ролью и карточкой клиента
     * @param result результаты проверки полей формы; в них добавляется ошибка карточки клиента
     * @return true, если карточка выбрана или роль не клиент; false, если у клиента нет карточки, тогда ошибка
     *          добавлена в result
     */
    private static boolean customerAccepted(UserForm form, BindingResult result) {
        if (!Role.CLIENT.equals(form.getRoleName()) || form.getCustomerId() != null) {
            return true;
        }
        result.rejectValue("customerId", "user.customer", "Выберите карточку клиента");
        return false;
    }

    /** Данные формы пользователя. */
    public static class UserForm {

        @NotBlank(message = "Введите логин")
        @Size(max = 50, message = "Логин не длиннее 50 символов")
        @Pattern(regexp = "[A-Za-z0-9._-]{3,50}",
                message = "Логин: от 3 до 50 символов, латинские буквы, цифры, точка, дефис, подчеркивание")
        private String login = "";

        @Size(max = 200, message = "Пароль не длиннее 200 символов")
        private String password = "";

        @NotBlank(message = "Выберите роль")
        private String roleName = Role.CLIENT;

        private Long customerId;

        /** ФИО сотрудника или администратора: любое число слов, только буквы. */
        @Size(max = 100, message = "ФИО не длиннее 100 символов")
        @LettersOnly(message = "В ФИО можно вводить только буквы, пробелы и дефис")
        private String fullName = "";

        /** Создает пустую форму пользователя: роль по умолчанию «клиент». */
        public UserForm() {
        }

        /**
         * Возвращает логин учетной записи из формы.
         *
         * @return логин — обязательное поле от 3 до 50 символов из латинских букв, цифр, точки, дефиса и
         *          подчеркивания
         */
        public String getLogin() {
            return login;
        }

        /**
         * Задает логин учетной записи в форме.
         *
         * @param login логин — обязательное поле от 3 до 50 символов из латинских букв, цифр, точки, дефиса и
         *          подчеркивания
         */
        public void setLogin(String login) {
            this.login = login;
        }

        /**
         * Возвращает пароль учетной записи; пустая строка при правке означает, что пароль не меняется.
         *
         * @return пароль от 8 до 200 символов и не длиннее 72 байт; при создании обязателен, при правке пустая строка
         *          оставляет пароль прежним
         */
        public String getPassword() {
            return password;
        }

        /**
         * Задает пароль учетной записи в форме.
         *
         * @param password пароль от 8 до 200 символов и не длиннее 72 байт; при создании обязателен, при правке
         *          пустая строка оставляет пароль прежним
         */
        public void setPassword(String password) {
            this.password = password;
        }

        /**
         * Возвращает название роли учетной записи из формы.
         *
         * @return название роли латиницей (CLIENT, STAFF или ADMIN) — обязательное поле
         */
        public String getRoleName() {
            return roleName;
        }

        /**
         * Задает название роли учетной записи в форме.
         *
         * @param roleName название роли латиницей (CLIENT, STAFF или ADMIN) — обязательное поле
         */
        public void setRoleName(String roleName) {
            this.roleName = roleName;
        }

        /**
         * Возвращает идентификатор карточки клиента, привязанной к учетной записи.
         *
         * @return идентификатор карточки клиента — обязателен для роли клиента, для остальных ролей не нужен; null,
         *          если карточка не выбрана
         */
        public Long getCustomerId() {
            return customerId;
        }

        /**
         * Задает идентификатор карточки клиента, привязываемой к учетной записи.
         *
         * @param customerId идентификатор карточки клиента — обязателен для роли клиента, для остальных ролей не
         *          нужен; null, если карточка не выбрана
         */
        public void setCustomerId(Long customerId) {
            this.customerId = customerId;
        }

        /**
         * Возвращает ФИО сотрудника или администратора из формы.
         *
         * @return фамилия, имя и отчество сотрудника или администратора — только буквы, пробелы и дефис, не длиннее
         *          100 символов; обязательны для этих ролей
         */
        public String getFullName() {
            return fullName;
        }

        /**
         * Задает ФИО сотрудника или администратора в форме.
         *
         * @param fullName фамилия, имя и отчество сотрудника или администратора — только буквы, пробелы и дефис, не
         *          длиннее 100 символов; обязательны для этих ролей
         */
        public void setFullName(String fullName) {
            this.fullName = fullName;
        }

    }

}
