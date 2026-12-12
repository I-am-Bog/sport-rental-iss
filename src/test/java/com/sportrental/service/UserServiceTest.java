package com.sportrental.service;

import com.sportrental.model.Customer;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.RoleRepository;
import com.sportrental.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static com.sportrental.testsupport.Checks.notFound;
import static com.sportrental.testsupport.Checks.refused;
import static com.sportrental.testsupport.Fixtures.customer;
import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка правил учетных записей: регистрация клиента, управление пользователями,
 * защита от смены собственной роли и удаления самого себя.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceTest {

    private static final String PASSWORD = "password123";
    private static final Pageable FIRST_PAGE = PageRequest.of(0, ListParams.PAGE_SIZE);

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private UserService service;

    private Role clientRole;
    private Role staffRole;
    private Customer ivanov;
    private User client;
    private User worker;
    private User admin;

    /**
     * Создает проверяемую службу учетных записей с заглушками хранилищ и кодировщика, который вместо хеша возвращает
     * строку hash с исходным паролем. Готовит роли клиента и сотрудника, карточку клиента Иванова и учетные записи
     * client, staff и admin; заглушки находят записи по логинам и номерам, роли — по именам, а сохраняемые объекты
     * возвращают без изменений.
     */
    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, roleRepository, customerRepository, passwordEncoder);
        clientRole = role(Role.CLIENT);
        staffRole = role(Role.STAFF);
        ivanov = customer(5L, "Иванов Пётр Сергеевич");
        client = user(3L, "client", clientRole, ivanov);
        worker = user(2L, "staff", staffRole, null);
        worker.setFullName("Соколов Андрей Викторович");
        admin = user(1L, "admin", role(Role.ADMIN), null);
        admin.setFullName("Рубцов Богдан Денисович");

        when(passwordEncoder.encode(any())).thenAnswer(call -> "hash{" + call.<CharSequence>getArgument(0) + "}");
        when(customerRepository.save(any(Customer.class))).thenAnswer(call -> call.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        when(roleRepository.findByName(Role.CLIENT)).thenReturn(Optional.of(clientRole));
        when(roleRepository.findByName(Role.STAFF)).thenReturn(Optional.of(staffRole));
        when(roleRepository.findByName(Role.ADMIN)).thenReturn(Optional.of(admin.getRole()));
        when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));
        when(userRepository.findByLogin("client")).thenReturn(Optional.of(client));
        when(userRepository.findByLogin("staff")).thenReturn(Optional.of(worker));
        when(userRepository.findByLogin("admin")).thenReturn(Optional.of(admin));
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.findById(2L)).thenReturn(Optional.of(worker));
        when(userRepository.findById(3L)).thenReturn(Optional.of(client));
    }

    /** Логин хранится без пробелов по краям и в нижнем регистре. */
    @Test
    @DisplayName("логин хранится без пробелов по краям и в нижнем регистре")
    void normalizeLogin() {
        assertEquals("", UserService.normalizeLogin(null));
        assertEquals("admin", UserService.normalizeLogin("  Admin "));
        assertEquals("client", UserService.normalizeLogin("CLIENT"));
    }

    /** ФИО хранится без пробелов по краям, двойные пробелы схлопываются. */
    @Test
    @DisplayName("ФИО хранится без пробелов по краям, двойные пробелы схлопываются")
    void normalizeName() {
        assertEquals("", UserService.normalizeName(null));
        assertEquals("Иванов Пётр Сергеевич", UserService.normalizeName("  Иванов   Пётр  Сергеевич  "));
        assertEquals("Иванов", UserService.normalizeName(" Иванов "));
    }

    /** Группа тестов «текущий пользователь». */
    @Nested
    @DisplayName("текущий пользователь")
    class Current {

        /** Учетная запись находится по логину из сеанса в любом регистре. */
        @Test
        @DisplayName("учетная запись находится по логину из сеанса в любом регистре")
        void getCurrent() {
            assertSame(admin, service.getCurrent(" ADMIN "));
            verify(userRepository).findByLogin("admin");
        }

        /** Неизвестная учетная запись не найдена. */
        @Test
        @DisplayName("неизвестная учетная запись не найдена")
        void unknown() {
            notFound("Учетная запись не найдена", () -> service.getCurrent("nobody"));
        }

        /** Выбранный вид каталога сохраняется в учетной записи. */
        @Test
        @DisplayName("выбранный вид каталога сохраняется в учетной записи")
        void chosenView() {
            client.setCatalogView(User.VIEW_TILES);
            assertEquals(User.VIEW_TILES, service.catalogView("client"));
            client.setCatalogView(User.VIEW_TABLE);
            assertEquals(User.VIEW_TABLE, service.catalogView("client"));
        }

        /** Без выбора клиенту показываются плитки, сотруднику и администратору — таблица. */
        @Test
        @DisplayName("без выбора клиенту показываются плитки, сотруднику и администратору — таблица")
        void defaultView() {
            assertEquals(User.VIEW_TILES, service.catalogView("client"));
            worker.setCatalogView("unsupported");
            assertEquals(User.VIEW_TABLE, service.catalogView("staff"));
            assertEquals(User.VIEW_TABLE, service.catalogView("admin"));
        }

        /** Вид каталога запоминается; неизвестное значение означает таблицу. */
        @Test
        @DisplayName("вид каталога запоминается; неизвестное значение означает таблицу")
        void setCatalogView() {
            service.setCatalogView("client", "tiles");
            assertEquals(User.VIEW_TILES, client.getCatalogView());
            service.setCatalogView("client", "table");
            assertEquals(User.VIEW_TABLE, client.getCatalogView());
            service.setCatalogView("client", "cards");
            assertEquals(User.VIEW_TABLE, client.getCatalogView());
            notFound("Учетная запись не найдена", () -> service.setCatalogView("nobody", "tiles"));
        }

        /** Пустой логин считается свободным без обращения к базе. */
        @Test
        @DisplayName("пустой логин считается свободным без обращения к базе")
        void loginTakenEmpty() {
            assertFalse(service.loginTaken(null));
            assertFalse(service.loginTaken("   "));
            verify(userRepository, never()).existsByLoginIgnoreCase(any());
        }

        /** Занятость логина проверяется без учета регистра. */
        @Test
        @DisplayName("занятость логина проверяется без учета регистра")
        void loginTaken() {
            when(userRepository.existsByLoginIgnoreCase("admin")).thenReturn(true);
            when(userRepository.existsByLoginIgnoreCase("free")).thenReturn(false);
            assertTrue(service.loginTaken(" Admin "));
            assertFalse(service.loginTaken("FREE"));
        }
    }

    /** Группа тестов «регистрация клиента». */
    @Nested
    @DisplayName("регистрация клиента")
    class Registration {

        /** Клиент регистрируется сам: карточка, роль клиента, пароль в виде хеша. */
        @Test
        @DisplayName("клиент регистрируется сам: карточка, роль клиента, пароль в виде хеша")
        void register() {
            User registered = service.register("  NeW_Client ", PASSWORD, "  Иванов   Пётр  Сергеевич  ",
                    " +7 900 000-00-11 ", "  mail@example.ru ");

            ArgumentCaptor<Customer> customerCaptor = ArgumentCaptor.forClass(Customer.class);
            verify(customerRepository).save(customerCaptor.capture());
            assertEquals("Иванов Пётр Сергеевич", customerCaptor.getValue().getFullName());
            assertEquals("+7 900 000-00-11", customerCaptor.getValue().getPhone());
            assertEquals("mail@example.ru", customerCaptor.getValue().getEmail());

            assertEquals("new_client", registered.getLogin());
            assertEquals("hash{" + PASSWORD + "}", registered.getPasswordHash());
            assertSame(clientRole, registered.getRole());
            assertSame(customerCaptor.getValue(), registered.getCustomer());
            assertNull(registered.getFullName());
            assertTrue(registered.isEnabled());
        }

        /** Пустая или слишком длинная почта не сохраняется. */
        @Test
        @DisplayName("пустая или слишком длинная почта не сохраняется")
        void emptyEmail() {
            assertNull(service.register("first", PASSWORD, "Иванов", "+7", null).getCustomer().getEmail());
            assertNull(service.register("second", PASSWORD, "Иванов", "+7", "   ").getCustomer().getEmail());
        }

        /** Логин должен содержать от 1 до 50 символов. */
        @Test
        @DisplayName("логин должен содержать от 1 до 50 символов")
        void loginLength() {
            refused("Логин должен содержать от 1 до 50 символов", () -> service.register("   ", PASSWORD, "Иванов", "+7", null));
            refused("Логин должен содержать от 1 до 50 символов",
                    () -> service.register("a".repeat(51), PASSWORD, "Иванов", "+7", null));
            assertEquals(50, service.register("a".repeat(50), PASSWORD, "Иванов", "+7", null).getLogin().length());
        }

        /** Занятый логин отклоняется. */
        @Test
        @DisplayName("занятый логин отклоняется")
        void loginTaken() {
            when(userRepository.existsByLoginIgnoreCase("client")).thenReturn(true);
            refused("Логин «client» уже занят",
                    () -> service.register(" CLIENT ", PASSWORD, "Иванов", "+7", null));
        }

        /** Пароль должен быть не короче 8 символов и не длиннее 72 байт. */
        @Test
        @DisplayName("пароль должен быть не короче 8 символов и не длиннее 72 байт")
        void passwordLength() {
            refused("Пароль должен быть не короче 8 символов",
                    () -> service.register("new", "1234567", "Иванов", "+7", null));
            refused("Пароль должен быть не короче 8 символов",
                    () -> service.register("new", null, "Иванов", "+7", null));
            refused("Пароль длиннее 72 байт, сократите его",
                    () -> service.register("new", "ё".repeat(37), "Иванов", "+7", null));
            assertEquals("hash{" + "a".repeat(72) + "}",
                    service.register("new", "a".repeat(72), "Иванов", "+7", null).getPasswordHash());
        }

        /** Не прошедшая регистрацию запись не сохраняется. */
        @Test
        @DisplayName("не прошедшая регистрацию запись не сохраняется")
        void nothingSaved() {
            when(userRepository.existsByLoginIgnoreCase("client")).thenReturn(true);
            refused("Логин «client» уже занят",
                    () -> service.register("client", "12", "Иванов", "+7", null));
            verify(customerRepository, never()).save(any());
            verify(userRepository, never()).save(any());
        }
    }

    /** Таблица пользователей передает фильтры в хранилище и возвращает последнюю страницу. */
    @Test
    @DisplayName("таблица пользователей передает фильтры в хранилище и возвращает последнюю страницу")
    void search() {
        PageImpl<User> page = new PageImpl<>(List.of(worker), FIRST_PAGE, 1);
        when(userRepository.search("%соколов%", staffRole.getId(), true, FIRST_PAGE)).thenReturn(page);
        Pageable beyond = PageRequest.of(6, ListParams.PAGE_SIZE);
        when(userRepository.search("%соколов%", 2L, true, beyond))
                .thenReturn(new PageImpl<>(List.of(), beyond, 1));

        assertSame(page, service.search(" соколов ", 2L, true, beyond));
        verify(userRepository).search("%соколов%", 2L, true, beyond);
    }

    /** Пустой поиск не превращается в фильтр. */
    @Test
    @DisplayName("пустой поиск не превращается в фильтр")
    void searchAll() {
        PageImpl<User> page = new PageImpl<>(List.of(admin, worker, client), FIRST_PAGE, 3);
        when(userRepository.search(null, null, null, FIRST_PAGE)).thenReturn(page);
        assertSame(page, service.search("  ", null, null, FIRST_PAGE));
    }

    /** Пользователь находится по номеру или не найден. */
    @Test
    @DisplayName("пользователь находится по номеру или не найден")
    void get() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(worker));
        assertSame(worker, service.get(2L));
        notFound("Пользователь не найден", () -> service.get(99L));
    }

    /** Роли и карточки клиентов берутся из хранилища в нужном порядке. */
    @Test
    @DisplayName("роли и карточки клиентов берутся из хранилища в нужном порядке")
    void rolesAndCustomers() {
        when(roleRepository.findAll(Sort.by(Sort.Direction.ASC, "id"))).thenReturn(List.of(clientRole, staffRole));
        when(customerRepository.findByDeletedFalseOrderByFullNameAsc()).thenReturn(List.of(ivanov));

        assertEquals(List.of(clientRole, staffRole), service.roles());
        assertEquals(List.of(ivanov), service.customers());
    }

    /** Группа тестов «создание учетной записи администратором». */
    @Nested
    @DisplayName("создание учетной записи администратором")
    class Creation {

        /** У сотрудника записывается ФИО, карточка клиента не нужна. */
        @Test
        @DisplayName("у сотрудника записывается ФИО, карточка клиента не нужна")
        void staff() {
            User created = service.create(" worker ", PASSWORD, "STAFF", null, "  Соколов   Андрей ");

            assertEquals("worker", created.getLogin());
            assertEquals("hash{" + PASSWORD + "}", created.getPasswordHash());
            assertSame(staffRole, created.getRole());
            assertEquals("Соколов Андрей", created.getFullName());
            assertNull(created.getCustomer());
        }

        /** У клиента к записи привязывается карточка. */
        @Test
        @DisplayName("у клиента к записи привязывается карточка")
        void client() {
            User created = service.create("client2", PASSWORD, "CLIENT", 5L, "Любое имя");
            assertSame(clientRole, created.getRole());
            assertSame(ivanov, created.getCustomer());
            assertNull(created.getFullName());
        }

        /** Клиенту без карточки и с несуществующей карточкой запись не создается. */
        @Test
        @DisplayName("клиенту без карточки и с несуществующей карточкой запись не создается")
        void clientWithoutCustomer() {
            assertNull(service.create("client3", PASSWORD, "CLIENT", null, null).getCustomer());
            notFound("Клиент не найден", () -> service.create("client4", PASSWORD, "CLIENT", 99L, null));
        }

        /** Неизвестная роль, занятый логин и слабый пароль не проходят. */
        @Test
        @DisplayName("неизвестная роль, занятый логин и слабый пароль не проходят")
        void refused() {
            notFound("Роль не найдена", () -> service.create("worker", PASSWORD, "BOSS", null, "Шеф"));
            com.sportrental.testsupport.Checks.refused("Логин должен содержать от 1 до 50 символов",
                    () -> service.create("", PASSWORD, "STAFF", null, "Шеф"));
            com.sportrental.testsupport.Checks.refused("Пароль должен быть не короче 8 символов",
                    () -> service.create("worker", "1234567", "STAFF", null, "Шеф"));
            verify(userRepository, never()).save(any());
        }
    }

    /** Группа тестов «правка учетной записи». */
    @Nested
    @DisplayName("правка учетной записи")
    class Editing {

        /** Ничего не изменилось — сохранять нечего. */
        @Test
        @DisplayName("ничего не изменилось — сохранять нечего")
        void unchanged() {
            assertFalse(service.update(2L, "STAFF", null, "Соколов Андрей Викторович", null, "admin"));
            assertFalse(service.update(3L, "CLIENT", 5L, "Любое имя", "", "admin"));
        }

        /** Смена роли, карточки, ФИО и пароля замечается. */
        @Test
        @DisplayName("смена роли, карточки, ФИО и пароля замечается")
        void changed() {
            assertTrue(service.update(2L, "CLIENT", 5L, null, "newpassword", "admin"));
            assertSame(clientRole, worker.getRole());
            assertSame(ivanov, worker.getCustomer());
            assertNull(worker.getFullName());
            assertEquals("hash{newpassword}", worker.getPasswordHash());
        }

        /** Новый пароль проверяется по тем же правилам. */
        @Test
        @DisplayName("новый пароль проверяется по тем же правилам")
        void weakPassword() {
            com.sportrental.testsupport.Checks.refused("Пароль должен быть не короче 8 символов",
                    () -> service.update(2L, "STAFF", null, "Соколов Андрей Викторович", "1234567", "admin"));
        }

        /** Клиенту можно подобрать другую карточку. */
        @Test
        @DisplayName("клиенту можно подобрать другую карточку")
        void anotherCustomer() {
            Customer petrova = customer(6L, "Петрова Анна Владимировна");
            when(customerRepository.findById(6L)).thenReturn(Optional.of(petrova));
            assertTrue(service.update(3L, "CLIENT", 6L, "Иванов Пётр Сергеевич", null, "admin"));
            assertSame(petrova, client.getCustomer());
            assertNull(client.getFullName());
        }

        /** Неизвестный пользователь или роль не найдены. */
        @Test
        @DisplayName("неизвестный пользователь или роль не найдены")
        void unknown() {
            notFound("Пользователь не найден", () -> service.update(99L, "STAFF", null, null, null, "admin"));
            notFound("Роль не найдена", () -> service.update(2L, "BOSS", null, null, null, "admin"));
        }

        /** Администратор не может поменять роль самому себе. */
        @Test
        @DisplayName("администратор не может поменять роль самому себе")
        void ownRole() {
            com.sportrental.testsupport.Checks.refused("Свою роль администратору менять нельзя",
                    () -> service.update(1L, "STAFF", null, null, null, "admin"));
            // собственная роль в поле формы не считается ошибкой
            assertFalse(service.update(1L, "ADMIN", null, "Рубцов Богдан Денисович", null, "admin"));
        }
    }

    /** Группа тестов «смена роли, блокировка и удаление». */
    @Nested
    @DisplayName("смена роли, блокировка и удаление")
    class Blocking {

        /** Та же роль не требует changes и не ищется в справочнике. */
        @Test
        @DisplayName("та же роль не требует changes и не ищется в справочнике")
        void sameRole() {
            assertFalse(service.changeRole(2L, "STAFF", "admin"));
            verify(roleRepository, never()).findByName("STAFF");
        }

        /** При смене роли карточка и ФИО приводятся в соответствие с ней. */
        @Test
        @DisplayName("при смене роли карточка и ФИО приводятся в соответствие с ней")
        void anotherRole() {
            assertTrue(service.changeRole(3L, "STAFF", "admin"));
            assertSame(staffRole, client.getRole());
            assertNull(client.getCustomer());

            worker.setCustomer(null);
            assertTrue(service.changeRole(2L, "CLIENT", "admin"));
            assertSame(clientRole, worker.getRole());
            assertNull(worker.getFullName());
            assertNull(worker.getCustomer());
        }

        /** При смене на клиента карточка клиента проверяется. */
        @Test
        @DisplayName("при смене на клиента карточка клиента проверяется")
        void clientNeedsCustomer() {
            worker.setCustomer(ivanov);
            when(customerRepository.findById(5L)).thenReturn(Optional.empty());
            notFound("Клиент не найден", () -> service.changeRole(2L, "CLIENT", "admin"));
        }

        /** Неизвестная роль и собственная роль администратора не меняются. */
        @Test
        @DisplayName("неизвестная роль и собственная роль администратора не меняются")
        void refused() {
            notFound("Роль не найдена", () -> service.changeRole(2L, "BOSS", "admin"));
            com.sportrental.testsupport.Checks.refused("Свою роль администратору менять нельзя",
                    () -> service.changeRole(1L, "STAFF", "admin"));
        }

        /** Собственную учетную запись администратор не блокирует, другие блокируются и разблокируются. */
        @Test
        @DisplayName("собственную учетную запись администратор не блокирует, другие блокируются и разблокируются")
        void setEnabled() {
            com.sportrental.testsupport.Checks.refused("Нельзя заблокировать собственную учетную запись",
                    () -> service.setEnabled(1L, false, "admin"));
            assertTrue(admin.isEnabled());

            service.setEnabled(3L, false, "admin");
            assertFalse(client.isEnabled());
            service.setEnabled(3L, true, "admin");
            assertTrue(client.isEnabled());
            notFound("Пользователь не найден", () -> service.setEnabled(99L, false, "admin"));
        }

        /** Удалить себя нельзя. */
        @Test
        @DisplayName("удалить себя нельзя")
        void deleteSelf() {
            com.sportrental.testsupport.Checks.refused("Нельзя удалить собственную учетную запись",
                    () -> service.delete(1L, "admin"));
            verify(userRepository, never()).delete(any(User.class));
        }

        /** Пользователя, который оформлял аренды, удалить нельзя. */
        @Test
        @DisplayName("пользователя, который оформлял аренды, удалить нельзя")
        void deleteWithRentals() {
            doThrow(new DataIntegrityViolationException("foreign key"))
                    .when(userRepository).delete(any(User.class));
            com.sportrental.testsupport.Checks.refused(
                    "Пользователь оформлял аренды, поэтому удалить его нельзя. Заблокируйте учетную запись.",
                    () -> service.delete(3L, "admin"));
        }

        /** Пользователь без аренд удаляется. */
        @Test
        @DisplayName("пользователь без аренд удаляется")
        void delete() {
            service.delete(3L, "admin");
            verify(userRepository).delete(client);
            verify(userRepository).flush();
            notFound("Пользователь не найден", () -> service.delete(99L, "admin"));
        }
    }

}
