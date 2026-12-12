package com.sportrental.service;

import com.sportrental.model.Customer;
import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка базы клиентов: правка данных и правила удаления карточки,
 * защищающие историю аренд и учетную запись клиента.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomerServiceTest {

    private static final Pageable FIRST_PAGE = PageRequest.of(0, ListParams.PAGE_SIZE);
    private static final String PHONE = "+7 900 000-00-01";

    @Mock private CustomerRepository customerRepository;
    @Mock private RentalRepository rentalRepository;
    @Mock private UserRepository userRepository;

    private CustomerService service;

    private Customer ivanov;
    private User account;

    /**
     * Создает проверяемую службу базы клиентов с заглушками трех хранилищ и готовит карточку клиента Иванова с
     * учетной записью ivanov. Заглушки возвращают сохраняемую карточку без изменений и находят ее по номеру 1.
     */
    @BeforeEach
    void setUp() {
        service = new CustomerService(customerRepository, rentalRepository, userRepository);
        ivanov = customer(1L, "Иванов Пётр Сергеевич");
        account = user(3L, "ivanov", role(Role.CLIENT), ivanov);
        ivanov.setPhone(PHONE);

        when(customerRepository.save(any(Customer.class))).thenAnswer(call -> call.getArgument(0));
        when(customerRepository.findById(1L)).thenReturn(Optional.of(ivanov));
    }

    /** Страница клиентов строится по строке поиска. */
    @Test
    @DisplayName("страница клиентов строится по строке поиска")
    void search() {
        PageImpl<Customer> page = new PageImpl<>(List.of(ivanov), FIRST_PAGE, 40);
        when(customerRepository.search("%Иванов%", FIRST_PAGE)).thenReturn(page);
        when(customerRepository.search(null, FIRST_PAGE)).thenReturn(page);
        assertSame(page, service.search(" Иванов ", FIRST_PAGE));
        assertSame(page, service.search("  ", FIRST_PAGE));
        verify(customerRepository).search("%Иванов%", FIRST_PAGE);
        verify(customerRepository).search(null, FIRST_PAGE);
    }

    /** Действующие клиенты читаются по алфавиту. */
    @Test
    @DisplayName("действующие клиенты читаются по алфавиту")
    void all() {
        when(customerRepository.findByDeletedFalseOrderByFullNameAsc()).thenReturn(List.of(ivanov));
        assertEquals(List.of(ivanov), service.all());
    }

    /** Карточка находится по номеру или не найдена. */
    @Test
    @DisplayName("карточка находится по номеру или не найдена")
    void get() {
        assertSame(ivanov, service.get(1L));
        notFound("Клиент не найден", () -> service.get(99L));
    }

    /** Новая карточка сохраняется без лишних пробелов. */
    @Test
    @DisplayName("новая карточка сохраняется без лишних пробелов")
    void create() {
        assertTrue(service.save(null, "  Иванов   Пётр  Сергеевич  ", " +7 900 000-00-11 ", "  mail@example.ru "));

        ArgumentCaptor<Customer> captor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(captor.capture());
        assertEquals("Иванов Пётр Сергеевич", captor.getValue().getFullName());
        assertEquals("+7 900 000-00-11", captor.getValue().getPhone());
        assertEquals("mail@example.ru", captor.getValue().getEmail());
        assertFalse(captor.getValue().isDeleted());
    }

    /** Пустая почта сохраняется как пустая. */
    @Test
    @DisplayName("пустая почта сохраняется как пустая")
    void createWithoutEmail() {
        service.save(null, "Иванов", PHONE, null);
        service.save(null, "Пётров", PHONE, "   ");

        ArgumentCaptor<Customer> captor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository, times(2)).save(captor.capture());
        assertNull(captor.getAllValues().get(0).getEmail());
        assertNull(captor.getAllValues().get(1).getEmail());
    }

    /** Правка без изменений не помечается как изменение. */
    @Test
    @DisplayName("правка без изменений не помечается как изменение")
    void unchanged() {
        assertFalse(service.save(1L, "Иванов Пётр Сергеевич", PHONE, null));
        verify(customerRepository, never()).save(any(Customer.class));
    }

    /** Измененные данные записываются в карточку. */
    @Test
    @DisplayName("измененные данные записываются в карточку")
    void changed() {
        assertTrue(service.save(1L, " Иванов П. С. ", " +7 900 000-00-11 ", "mail@example.ru"));
        assertEquals("Иванов П. С.", ivanov.getFullName());
        assertEquals("+7 900 000-00-11", ivanov.getPhone());
        assertEquals("mail@example.ru", ivanov.getEmail());
    }

    /** Клиента с открытой арендой или бронью удалить нельзя. */
    @Test
    @DisplayName("клиента с открытой арендой или бронью удалить нельзя")
    void deleteWithOpenRentals() {
        when(rentalRepository.existsByCustomerIdAndStatusIn(1L,
                List.of(Rental.Status.BOOKED, Rental.Status.ACTIVE))).thenReturn(true);
        refused("У клиента «Иванов Пётр Сергеевич» есть открытые аренды или брони. "
                + "Завершите или отмените их, затем удалите карточку.", () -> service.delete(1L));
        assertFalse(ivanov.isDeleted());
    }

    /** Клиент без открытых аренд помечается удаленным; без учетной записи возвращается false. */
    @Test
    @DisplayName("клиент без открытых аренд помечается удаленным; без учетной записи возвращается false")
    void delete() {
        assertFalse(service.delete(1L));
        assertTrue(ivanov.isDeleted());
        verify(userRepository).findAllByCustomerId(1L);
        verify(rentalRepository).existsByCustomerIdAndStatusIn(1L,
                List.of(Rental.Status.BOOKED, Rental.Status.ACTIVE));
    }

    /** При удалении карточки учетная запись клиента блокируется. */
    @Test
    @DisplayName("при удалении карточки учетная запись клиента блокируется")
    void deleteBlocksAccount() {
        when(userRepository.findAllByCustomerId(1L)).thenReturn(List.of(account));
        assertTrue(service.delete(1L));
        assertFalse(account.isEnabled());
    }

    /** Повторное удаление ничего не делает и не проверяет аренды. */
    @Test
    @DisplayName("повторное удаление ничего не делает и не проверяет аренды")
    void deleteTwice() {
        ivanov.setDeleted(true);
        assertFalse(service.delete(1L));
        verify(rentalRepository, never()).existsByCustomerIdAndStatusIn(any(), anyCollection());
        verify(userRepository, never()).findAllByCustomerId(any());
    }

    /** Восстановление карточки снимает пометку и включает учетную запись. */
    @Test
    @DisplayName("восстановление карточки снимает пометку и включает учетную запись")
    void restore() {
        ivanov.setDeleted(true);
        account.setEnabled(false);
        when(userRepository.findAllByCustomerId(1L)).thenReturn(List.of(account));

        service.restore(1L);
        assertFalse(ivanov.isDeleted());
        assertTrue(account.isEnabled());
        notFound("Клиент не найден", () -> service.restore(99L));
    }

}
