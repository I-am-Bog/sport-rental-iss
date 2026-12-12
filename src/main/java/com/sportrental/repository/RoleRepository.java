package com.sportrental.repository;

import com.sportrental.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Хранилище ролей учетных записей. Ролей немного и почти не меняются: их читают для списка ролей и находят по
 * названию при регистрации и правке пользователей.
 */
public interface RoleRepository extends JpaRepository<Role, Long> {

    /**
     * Находит роль по точному названию.
     *
     * @param name точное название роли с учетом регистра, например ADMIN
     * @return роль с таким названием или Optional.empty, если роли с ним нет
     */
    Optional<Role> findByName(String name);

}
