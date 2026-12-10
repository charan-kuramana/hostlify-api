package com.hostlify.module.auth.repository;

import com.hostlify.module.auth.entity.AuthUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AuthUserRepository extends JpaRepository<AuthUser, Long> {
    Optional<AuthUser> findByEmail(String email);
    Optional<AuthUser> findByUuid(String uuid);
    boolean existsByEmail(String email);

    /** Accounts whose mobile number ends in these 10 digits (ignores +91, spaces, dashes). */
    @Query(value = "SELECT * FROM auth_users WHERE is_deleted = false "
            + "AND right(regexp_replace(coalesce(mobile, ''), '[^0-9]', '', 'g'), 10) = :m "
            + "AND (CAST(:role AS varchar) IS NULL OR role = CAST(:role AS varchar))", nativeQuery = true)
    List<AuthUser> findByMobile10(@Param("m") String mobile10, @Param("role") String role);
}
