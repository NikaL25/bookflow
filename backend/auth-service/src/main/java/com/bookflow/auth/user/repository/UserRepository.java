package com.bookflow.auth.user.repository;

import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.user.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    long countByEnabledTrue();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT DISTINCT u
            FROM User u
            JOIN u.roles r
            WHERE u.enabled = true AND r.name = :roleName
            """)
    List<User> findActiveUsersByRoleForUpdate(@Param("roleName") RoleName roleName);

    @Query("""
            SELECT u
            FROM User u
            WHERE (:enabled IS NULL OR u.enabled = :enabled)
              AND (
                  :searchPattern IS NULL
                  OR LOWER(u.firstName) LIKE :searchPattern
                  OR LOWER(u.lastName) LIKE :searchPattern
                  OR LOWER(u.email) LIKE :searchPattern
              )
            """)
    Page<User> searchUsers(
            @Param("searchPattern") String searchPattern,
            @Param("enabled") Boolean enabled,
            Pageable pageable
    );
}
