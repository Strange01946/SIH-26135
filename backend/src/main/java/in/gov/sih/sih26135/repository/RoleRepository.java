package in.gov.sih.sih26135.repository;

import in.gov.sih.sih26135.entity.Role;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface RoleRepository extends JpaRepository<Role, Long> {

  Optional<Role> findByRoleCode(String roleCode);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM Role r WHERE r.id = :id")
  Optional<Role> findByIdForUpdate(@Param("id") Long id);

  boolean existsByRoleCode(String roleCode);
}
