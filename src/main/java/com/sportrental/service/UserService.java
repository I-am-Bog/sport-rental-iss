package com.sportrental.service;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import com.sportrental.model.Customer;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.RoleRepository;
import com.sportrental.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Учетные записи: регистрация новых клиентов и управление пользователями.
 * Пароли хранятся только в виде хеша BCrypt, роль при регистрации всегда «клиент»,
 * сменить роль или заблокировать учетную запись может только администратор.
 * Логины хранятся и сравниваются в нижнем регистре: «Admin» и «admin» — одна учетная запись.
 */
@Service
public class UserService {

    /** Минимальная длина пароля в символах. */
    public static final int MIN_PASSWORD_LENGTH = 8;

    /** Максимальная длина пароля в байтах: таково ограничение алгоритма BCrypt. */
    public static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * Создает службу учетных записей.
     *
     * @param userRepository хранилище учетных записей
     * @param roleRepository хранилище ролей
     * @param customerRepository хранилище клиентов, из него берется карточка клиента для учетной записи
     * @param passwordEncoder кодировщик паролей BCrypt, в нем пароль превращается в хеш
     */
    public UserService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       CustomerRepository customerRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
    }

    // ------------------------------------------------------------------ нормализация значений

    /**
     * Логин в том виде, в каком он хранится и ищется: без пробелов по краям и в нижнем регистре.
     *
     * @param login логин, как его ввел пользователь; может быть null
     * @return логин без пробелов по краям и в нижнем регистре; пустая строка, если передан null
     */
    public static String normalizeLogin(String login) {
        return login == null ? "" : login.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * ФИО в том виде, в каком оно хранится: без пробелов по краям, двойные пробелы схлопываются.
     *
     * @param name ФИО, как его ввел пользователь; может быть null
     * @return ФИО без пробелов по краям и с одинарными пробелами между словами; пустая строка, если передан null
     */
    public static String normalizeName(String name) {
        return name == null ? "" : name.trim().replaceAll("\\s+", " ");
    }

    // ------------------------------------------------------------------ текущий пользователь

    /**
     * Учетная запись вошедшего пользователя по логину из сеанса.
     *
     * @param login логин вошедшего пользователя из сеанса в любом регистре
     * @return учетная запись пользователя, никогда не null
     * @throws ResourceNotFoundException если учетная запись с таким логином не найдена
     */
    @Transactional(readOnly = true)
    public User getCurrent(String login) {
        return userRepository.findByLogin(normalizeLogin(login))
                .orElseThrow(() -> new ResourceNotFoundException("Учетная запись не найдена"));
    }

    /**
     * Вид каталога для пользователя: выбранный им ранее, а если он еще не выбирал —
     * по умолчанию для роли (клиенту показываются плитки, сотруднику и администратору — таблица).
     *
     * @param login логин вошедшего пользователя из сеанса
     * @return вид каталога tiles или table, выбранный пользователем, либо вид по умолчанию для его роли
     */
    @Transactional(readOnly = true)
    public String catalogView(String login) {
        String view = getCurrent(login).getCatalogView();
        if (User.VIEW_TILES.equals(view) || User.VIEW_TABLE.equals(view)) {
            return view;
        }
        return getCurrent(login).hasRole(Role.CLIENT) ? User.VIEW_TILES : User.VIEW_TABLE;
    }

    /**
     * Запоминает выбранный пользователем вид каталога.
     *
     * @param login логин вошедшего пользователя из сеанса
     * @param view выбранный вид каталога: tiles для плиток; любое другое значение, включая null, означает таблицу
     * @throws ResourceNotFoundException если учетная запись не найдена
     */
    @Transactional
    public void setCatalogView(String login, String view) {
        getCurrent(login).setCatalogView(User.VIEW_TILES.equals(view) ? User.VIEW_TILES : User.VIEW_TABLE);
    }

    // ------------------------------------------------------------------ регистрация

    /**
     * Занят ли логин: проверка нужна для сообщения рядом с полем формы регистрации.
     *
     * @param login проверяемый логин в любом регистре
     * @return true, если учетная запись с таким логином уже есть; false для пустого логина, в этом случае база не
     *          читается
     */
    @Transactional(readOnly = true)
    public boolean loginTaken(String login) {
        return !normalizeLogin(login).isEmpty() && userRepository.existsByLoginIgnoreCase(normalizeLogin(login));
    }

    /**
     * Регистрация нового клиента. Сначала проверяется, что логин свободен, а пароль не короче
     * заданной длины, затем для клиента создается карточка и учетная запись с ролью клиента.
     * Пароль сохраняется только в виде хеша, логин — в нижнем регистре.
     *
     * @param login логин новой учетной записи; сохраняется в нижнем регистре
     * @param password пароль в открытом виде; сохраняется только его хеш
     * @param fullName ФИО клиента для карточки; пробелы по краям обрезаются, двойные пробелы схлопываются
     * @param phone телефон клиента; пробелы по краям обрезаются
     * @param email адрес почты клиента; null или пустая строка означают, что почты нет
     * @return сохраненная учетная запись с ролью клиента и привязанной карточкой клиента
     * @throws OperationNotAllowedException если логин пуст, длиннее 50 символов или уже занят либо пароль короче 8
     *          символов или длиннее 72 байт
     * @throws ResourceNotFoundException если в справочнике нет роли клиента
     */
    @Transactional
    public User register(String login, String password, String fullName, String phone, String email) {
        checkLoginFree(login);
        checkPassword(password);
        Role clientRole = findRole(Role.CLIENT);

        Customer customer = new Customer();
        customer.setFullName(normalizeName(fullName));
        customer.setPhone(phone.trim());
        customer.setEmail(email == null || email.isBlank() ? null : email.trim());
        User user = new User();
        user.setLogin(normalizeLogin(login));
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(clientRole);
        user.setCustomer(customerRepository.save(customer));
        return userRepository.save(user);
    }

    // ------------------------------------------------------------------ управление пользователями

    /**
     * Таблица пользователей с поиском по логину, имени клиента и ФИО, фильтрами по роли и блокировке.
     *
     * @param search строка поиска по логину, имени клиента и ФИО сотрудника; пустая строка или null означают, что
     *          фильтр не нужен
     * @param roleId идентификатор роли — фильтр; null означает любую роль
     * @param enabled признак блокировки — фильтр: true отбирает только включенные учетные записи, false только
     *          заблокированные; null означает все записи
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница учетных записей, подошедших под условия; пустая, если совпадений нет; при номере страницы за
     *          пределами списка — последняя существующая страница
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public Page<User> search(String search, Long roleId, Boolean enabled, Pageable pageable) {
        return ListParams.fetch(pageable,
                page -> userRepository.search(ListParams.pattern(search), roleId, enabled, page));
    }

    /**
     * Загружает учетную запись по идентификатору. Если учетной записи с таким идентификатором нет, выбрасывается
     * ResourceNotFoundException, и пользователь видит страницу 404.
     *
     * @param id идентификатор учетной записи
     * @return учетная запись, никогда не null
     * @throws ResourceNotFoundException если учетная запись с таким идентификатором не найдена
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public User get(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Пользователь не найден"));
    }

    /**
     * Роли из справочника, они подставляются в форму.
     *
     * @return все роли по возрастанию идентификаторов; пустой список, если справочник пуст
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public List<Role> roles() {
        return roleRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Действующие карточки клиентов, из которых администратор выбирает карточку для учетной записи клиента.
     *
     * @return действующие клиенты по алфавиту ФИО; пустой список, если действующих клиентов нет
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public List<Customer> customers() {
        return customerRepository.findByDeletedFalseOrderByFullNameAsc();
    }

    /**
     * Создание учетной записи администратором: сотрудника, второго администратора или клиента.
     * У клиента к записи привязывается карточка клиента, у сотрудника и администратора
     * записывается их ФИО.
     *
     * @param login логин новой учетной записи; сохраняется в нижнем регистре
     * @param password пароль в открытом виде; сохраняется только его хеш
     * @param roleName имя роли новой записи: CLIENT, STAFF или ADMIN
     * @param customerId идентификатор карточки клиента; обязателен для роли клиента, для остальных ролей не
     *          используется
     * @param fullName ФИО сотрудника или администратора; для роли клиента не используется
     * @return сохраненная учетная запись
     * @throws OperationNotAllowedException если логин пуст, длиннее 50 символов или уже занят либо пароль короче 8
     *          символов или длиннее 72 байт
     * @throws ResourceNotFoundException если не найдены роль или карточка клиента
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public User create(String login, String password, String roleName, Long customerId, String fullName) {
        checkLoginFree(login);
        checkPassword(password);
        Role role = findRole(roleName);
        User user = new User();
        user.setLogin(normalizeLogin(login));
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role);
        user.setCustomer(customerFor(role, customerId));
        user.setFullName(staffNameFor(role, fullName));
        return userRepository.save(user);
    }

    /**
     * Правка учетной записи: роль, карточка клиента или ФИО и при необходимости новый пароль.
     * Возвращает true, только если хотя бы одно поле действительно изменилось: по этому признаку
     * страница решает, показывать ли сообщение «Изменения сохранены».
     *
     * @param id идентификатор учетной записи
     * @param roleName новое имя роли
     * @param customerId идентификатор новой карточки клиента; учитывается только для роли клиента, у остальных ролей
     *          карточка отвязывается
     * @param fullName новое ФИО сотрудника или администратора; для роли клиента не используется и очищается
     * @param newPassword новый пароль в открытом виде; null или пустая строка означают, что пароль не меняется
     * @param adminLogin логин администратора, выполняющего правку: по нему закрывается смена роли собственной учетной
     *          записи
     * @return true, если изменились роль, карточка, ФИО или пароль; false, если все значения совпали с прежними
     * @throws OperationNotAllowedException если администратор меняет роль собственной учетной записи либо новый
     *          пароль короче 8 символов или длиннее 72 байт
     * @throws ResourceNotFoundException если не найдены учетная запись, роль, карточка клиента или учетная запись
     *          администратора
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public boolean update(Long id, String roleName, Long customerId, String fullName,
                          String newPassword, String adminLogin) {
        User user = get(id);
        Role role = findRole(roleName);
        checkOwnRole(user, roleName, adminLogin);

        boolean changed = false;
        if (!role.getName().equals(user.getRole().getName())) {
            user.setRole(role);
            changed = true;
        }
        Customer customer = customerFor(role, customerId);
        Long oldCustomerId = user.getCustomer() == null ? null : user.getCustomer().getId();
        if (!Objects.equals(oldCustomerId, customer == null ? null : customer.getId())) {
            user.setCustomer(customer);
            changed = true;
        }
        String staffName = staffNameFor(role, fullName);
        if (!Objects.equals(user.getFullName(), staffName)) {
            user.setFullName(staffName);
            changed = true;
        }
        if (newPassword != null && !newPassword.isBlank()) {
            checkPassword(newPassword);
            user.setPasswordHash(passwordEncoder.encode(newPassword));
            changed = true;
        }
        return changed;
    }

    /**
     * Смена роли, ее выполняет администратор. Возвращает true, если роль действительно изменилась.
     *
     * @param id идентификатор учетной записи
     * @param roleName новое имя роли
     * @param adminLogin логин администратора, выполняющего смену: по нему закрывается смена роли собственной учетной
     *          записи
     * @return true, если роль изменилась; false, если у записи уже такая роль, тогда запись не меняется
     * @throws OperationNotAllowedException если администратор меняет роль собственной учетной записи
     * @throws ResourceNotFoundException если не найдены новая роль, карточка клиента при смене на клиента или учетная
     *          запись администратора
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public boolean changeRole(Long id, String roleName, String adminLogin) {
        User user = get(id);
        checkOwnRole(user, roleName, adminLogin);
        if (roleName.equals(user.getRole().getName())) {
            return false;
        }
        Role role = findRole(roleName);
        user.setRole(role);
        user.setCustomer(customerFor(role, user.getCustomer() == null ? null : user.getCustomer().getId()));
        user.setFullName(staffNameFor(role, user.getFullName()));
        return true;
    }

    /**
     * Блокировка и разблокировка учетной записи. Заблокированный пользователь не может войти.
     *
     * @param id идентификатор учетной записи
     * @param enabled true включает учетную запись, false блокирует
     * @param adminLogin логин администратора, выполняющего действие: по нему определяется собственная запись
     * @throws OperationNotAllowedException если администратор пытается заблокировать собственную учетную запись
     * @throws ResourceNotFoundException если не найдена учетная запись пользователя или администратора
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void setEnabled(Long id, boolean enabled, String adminLogin) {
        User user = get(id);
        if (user.getId().equals(getCurrent(adminLogin).getId())) {
            throw new OperationNotAllowedException("Нельзя заблокировать собственную учетную запись");
        }
        user.setEnabled(enabled);
    }

    /**
     * Удаление учетной записи. Сотрудника, который оформлял аренды, удалить нельзя.
     *
     * @param id идентификатор учетной записи
     * @param adminLogin логин администратора, выполняющего удаление: по нему определяется собственная запись
     * @throws OperationNotAllowedException если администратор удаляет собственную учетную запись либо пользователь
     *          оформлял аренды и база отказала в удалении
     * @throws ResourceNotFoundException если не найдена учетная запись пользователя или администратора
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(Long id, String adminLogin) {
        User user = get(id);
        if (user.getId().equals(getCurrent(adminLogin).getId())) {
            throw new OperationNotAllowedException("Нельзя удалить собственную учетную запись");
        }
        try {
            userRepository.delete(user);
            userRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new OperationNotAllowedException(
                    "Пользователь оформлял аренды, поэтому удалить его нельзя. Заблокируйте учетную запись.");
        }
    }

    // ------------------------------------------------------------------ вспомогательные методы

    /**
     * Проверяет логин новой учетной записи: после приведения к нижнему регистру он не пуст, не длиннее 50 символов и
     * еще не занят. При нарушении выбрасывается OperationNotAllowedException.
     *
     * @param login логин в любом регистре; может быть null
     * @throws OperationNotAllowedException если логин пуст, длиннее 50 символов или уже занят
     */
    private void checkLoginFree(String login) {
        String normalized = normalizeLogin(login);
        if (normalized.isEmpty() || normalized.length() > 50) {
            throw new OperationNotAllowedException("Логин должен содержать от 1 до 50 символов");
        }
        if (userRepository.existsByLoginIgnoreCase(normalized)) {
            throw new OperationNotAllowedException("Логин «" + normalized + "» уже занят");
        }
    }

    /**
     * Проверяет пароль: он задан, не короче 8 символов и не длиннее 72 байт в кодировке UTF-8, как требует алгоритм
     * BCrypt. При нарушении выбрасывается OperationNotAllowedException.
     *
     * @param password пароль в открытом виде; может быть null
     * @throws OperationNotAllowedException если пароль не задан, короче 8 символов или длиннее 72 байт
     */
    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new OperationNotAllowedException("Пароль должен быть не короче " + MIN_PASSWORD_LENGTH + " символов");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new OperationNotAllowedException("Пароль длиннее " + MAX_PASSWORD_BYTES + " байт, сократите его");
        }
    }

    /**
     * Администратор не может поменять роль собственной учетной записи: иначе он остался бы без прав.
     *
     * @param user учетная запись, роль которой меняется
     * @param newRoleName название новой роли
     * @param adminLogin логин администратора, который меняет роль
     * @throws OperationNotAllowedException если администратор меняет роль собственной учетной записи
     * @throws ResourceNotFoundException если не найдена учетная запись администратора
     */
    private void checkOwnRole(User user, String newRoleName, String adminLogin) {
        if (user.getId().equals(getCurrent(adminLogin).getId())
                && !newRoleName.equals(user.getRole().getName())) {
            throw new OperationNotAllowedException("Свою роль администратору менять нельзя");
        }
    }

    /**
     * Находит роль в справочнике по названию. Если роли с таким названием нет, выбрасывается
     * ResourceNotFoundException.
     *
     * @param roleName название роли латиницей с учетом регистра: CLIENT, STAFF или ADMIN
     * @return роль из справочника, никогда не null
     * @throws ResourceNotFoundException если роль с таким названием не найдена
     */
    private Role findRole(String roleName) {
        return roleRepository.findByName(roleName)
                .orElseThrow(() -> new ResourceNotFoundException("Роль не найдена"));
    }

    /**
     * Карточка клиента привязывается только к учетной записи с ролью клиента.
     *
     * @param role роль учетной записи
     * @param customerId идентификатор карточки клиента; учитывается только для роли клиента
     * @return карточка клиента для роли клиента, иначе null
     * @throws ResourceNotFoundException если карточка клиента с таким идентификатором не найдена
     */
    private Customer customerFor(Role role, Long customerId) {
        if (customerId == null || !Role.CLIENT.equals(role.getName())) {
            return null;
        }
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент не найден"));
    }

    /**
     * ФИО хранится у сотрудника и администратора; у клиента вместо него действует карточка клиента.
     *
     * @param role роль учетной записи
     * @param fullName ФИО, как его ввел пользователь; может быть null
     * @return ФИО без пробелов по краям и с одинарными пробелами между словами, пустая строка, если ФИО не задано;
     *          null для роли клиента
     */
    private static String staffNameFor(Role role, String fullName) {
        return Role.CLIENT.equals(role.getName()) ? null : normalizeName(fullName);
    }

}
