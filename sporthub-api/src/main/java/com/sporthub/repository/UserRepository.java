package com.sporthub.repository;

import com.sporthub.entity.User;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository
    extends JpaRepository<User, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<User> {

  Optional<User> findByEmailIgnoreCase(String email);

  @org.springframework.data.jpa.repository.Query(
      "select distinct u from User u join u.userRoles ur where ur.role.name='ADMIN' and"
          + " u.status=com.sporthub.enums.UserStatus.ACTIVE")
  java.util.List<User> findSupportAdmins();

  @org.springframework.data.jpa.repository.Query(
      "select u from User u where u.status=com.sporthub.enums.UserStatus.ACTIVE "
      + "and exists(select ur from UserRole ur where ur.user=u and ur.role.name<>'USER') order by u.id")
  java.util.List<User> findSupportEmailCandidates();

  boolean existsByUsername(String username);

  boolean existsByEmail(String email);

  Optional<User> findByUsername(String username);

  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query("select u from User u where u.id = :id")
  Optional<User> findLockedById(@org.springframework.data.repository.query.Param("id") Long id);

  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query(
      "select u from User u where u.username = :username")
  Optional<User> findLockedByUsername(
      @org.springframework.data.repository.query.Param("username") String username);

  Optional<User> findByEmail(String email);

  @EntityGraph(attributePaths = {"userRoles", "userRoles.role"})
  Optional<User> findWithRolesByUsername(String username);

  Page<User> findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
      String username, String email, Pageable pageable);

  @EntityGraph(attributePaths = {"userRoles", "userRoles.role"})
  Optional<User> findWithRolesById(Long id);
}
