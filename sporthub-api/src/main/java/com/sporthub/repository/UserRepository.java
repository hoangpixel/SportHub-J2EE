package com.sporthub.repository;

import com.sporthub.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    @EntityGraph(attributePaths = {
        "userRoles",
        "userRoles.role"
    })
    Optional<User> findWithRolesByUsername(String username);

    Page<User> findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
        String username,
        String email,
        Pageable pageable
    );

    @EntityGraph(attributePaths = {
        "userRoles",
        "userRoles.role"
    })
    Optional<User> findWithRolesById(Long id);

    @Query("""
            select distinct user from User user
            join user.userRoles userRole join userRole.role role
            left join fetch user.profile profile
            where user.status = com.sporthub.enums.UserStatus.ACTIVE
              and upper(role.name) = upper(:roleName)
              and (:keyword = '' or lower(user.username) like lower(concat('%', :keyword, '%'))
                   or lower(coalesce(profile.fullName, '')) like lower(concat('%', :keyword, '%')))
            order by user.username
            """)
    List<User> findActivePeopleByRole(@Param("roleName") String roleName, @Param("keyword") String keyword,
            Pageable pageable);
}
