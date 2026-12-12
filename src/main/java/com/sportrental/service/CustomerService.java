package com.sportrental.service;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import com.sportrental.model.Customer;
import com.sportrental.model.Rental;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * База клиентов пункта проката: просмотр, поиск, добавление, правка и удаление.
 * Работает с базой клиентов только сотрудник, клиент видит лишь свои данные.
 *
 * <p>Карточка клиента связана с арендами, поэтому удаляется не физически, а пометкой:
 * завершенные аренды остаются в истории под именем клиента, а новые аренды на удаленную
 * карточку не оформляются. Удалить можно клиента без открытых аренд (броней и выданного
 * инвентаря). Привязанная учетная запись клиента при удалении блокируется, при восстановлении
 * карточки — включается снова.</p>
 */
@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final RentalRepository rentalRepository;
    private final UserRepository userRepository;

    /**
     * Создает службу базы клиентов.
     *
     * @param customerRepository хранилище клиентов
     * @param rentalRepository хранилище аренд, по нему проверяются открытые аренды и брони клиента
     * @param userRepository хранилище учетных записей, по нему находятся учетные записи клиента при удалении и
     *          восстановлении карточки
     */
    public CustomerService(CustomerRepository customerRepository,
                           RentalRepository rentalRepository,
                           UserRepository userRepository) {
        this.customerRepository = customerRepository;
        this.rentalRepository = rentalRepository;
        this.userRepository = userRepository;
    }

    /**
     * Клиенты с поиском по имени, телефону и почте, сортировкой и страницами.
     *
     * @param search строка поиска по имени, телефону и почте; пустая строка или null означают, что фильтр не нужен
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница клиентов вместе с удаленными карточками; при номере страницы за пределами списка — последняя
     *          существующая страница
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public Page<Customer> search(String search, Pageable pageable) {
        return ListParams.fetch(pageable,
                page -> customerRepository.search(ListParams.pattern(search), page));
    }

    /**
     * Действующие клиенты по алфавиту, для списка выбора в форме выдачи.
     *
     * @return действующие клиенты по алфавиту ФИО; пустой список, если действующих клиентов нет
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public List<Customer> all() {
        return customerRepository.findByDeletedFalseOrderByFullNameAsc();
    }

    /**
     * Загружает карточку клиента по идентификатору, включая удаленные карточки, например для страницы правки или
     * восстановления. Если клиента с таким идентификатором нет, выбрасывается ResourceNotFoundException, и
     * пользователь видит страницу 404.
     *
     * @param id идентификатор клиента
     * @return карточка клиента, никогда не null
     * @throws ResourceNotFoundException если клиент с таким идентификатором не найден
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public Customer get(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент не найден"));
    }

    /**
     * Добавление нового клиента или правка данных существующего. Возвращает true, если это
     * новая карточка или хотя бы одно поле изменилось; иначе false, и страница не показывает
     * сообщение об успехе.
     *
     * @param id идентификатор редактируемого клиента или null для новой карточки
     * @param fullName ФИО клиента; пробелы по краям обрезаются, двойные пробелы схлопываются
     * @param phone телефон клиента; пробелы по краям обрезаются
     * @param email адрес почты; null или пустая строка означают, что почты нет
     * @return true, если создана новая карточка или изменилось хотя бы одно поле; false, если данные совпали с
     *          прежними
     * @throws ResourceNotFoundException если при правке клиент с таким идентификатором не найден
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean save(Long id, String fullName, String phone, String email) {
        String name = UserService.normalizeName(fullName);
        String contactPhone = phone.trim();
        String contactEmail = email == null || email.isBlank() ? null : email.trim();
        if (id == null) {
            Customer customer = new Customer();
            customer.setFullName(name);
            customer.setPhone(contactPhone);
            customer.setEmail(contactEmail);
            customerRepository.save(customer);
            return true;
        }
        Customer customer = get(id);
        boolean changed = !Objects.equals(customer.getFullName(), name)
                || !Objects.equals(customer.getPhone(), contactPhone)
                || !Objects.equals(customer.getEmail(), contactEmail);
        if (changed) {
            customer.setFullName(name);
            customer.setPhone(contactPhone);
            customer.setEmail(contactEmail);
        }
        return changed;
    }

    /**
     * Удаление карточки клиента. Отказывают только если у клиента есть открытые аренды (брони
     * или выданный инвентарь). Завершенные аренды остаются, карточка помечается как удаленной,
     * а привязанная учетная запись блокируется, чтобы удаленный клиент не продолжал бронировать.
     * Возвращает true, если вместе с карточкой заблокирована учетная запись клиента.
     *
     * @param id идентификатор клиента
     * @return true, если у карточки была учетная запись и она заблокирована; false, если учетной записи нет или
     *          карточка уже удалена
     * @throws OperationNotAllowedException если у клиента есть открытые аренды или брони
     * @throws ResourceNotFoundException если клиент с таким идентификатором не найден
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean delete(Long id) {
        Customer customer = get(id);
        if (customer.isDeleted()) {
            return false;
        }
        if (rentalRepository.existsByCustomerIdAndStatusIn(id,
                List.of(Rental.Status.BOOKED, Rental.Status.ACTIVE))) {
            throw new OperationNotAllowedException("У клиента «" + customer.getFullName()
                    + "» есть открытые аренды или брони. Завершите или отмените их, затем удалите карточку.");
        }
        customer.setDeleted(true);
        // у карточки, созданной при регистрации, есть учетная запись клиента; она блокируется
        List<User> accounts = userRepository.findAllByCustomerId(id);
        accounts.forEach(user -> user.setEnabled(false));
        return !accounts.isEmpty();
    }

    /**
     * Возврат удаленной карточки: пометка снимается, клиент снова доступен для выбора, его учетная запись включается.
     *
     * @param id идентификатор ранее удаленного клиента
     * @throws ResourceNotFoundException если клиент с таким идентификатором не найден
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public void restore(Long id) {
        get(id).setDeleted(false);
        userRepository.findAllByCustomerId(id).forEach(user -> user.setEnabled(true));
    }

}
