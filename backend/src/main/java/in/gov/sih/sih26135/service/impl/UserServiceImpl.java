package in.gov.sih.sih26135.service.impl;

import in.gov.sih.sih26135.dto.request.AssignUserRoleRequest;
import in.gov.sih.sih26135.dto.request.CreateUserRequest;
import in.gov.sih.sih26135.dto.request.UpdateUserRequest;
import in.gov.sih.sih26135.dto.response.UserResponse;
import in.gov.sih.sih26135.dto.response.UserRoleResponse;
import in.gov.sih.sih26135.entity.RefUserStatus;
import in.gov.sih.sih26135.entity.Role;
import in.gov.sih.sih26135.entity.User;
import in.gov.sih.sih26135.entity.UserRole;
import in.gov.sih.sih26135.entity.UserRoleId;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import in.gov.sih.sih26135.mapper.UserMapper;
import in.gov.sih.sih26135.mapper.UserRoleMapper;
import in.gov.sih.sih26135.repository.RefUserStatusRepository;
import in.gov.sih.sih26135.repository.RoleRepository;
import in.gov.sih.sih26135.repository.UserRepository;
import in.gov.sih.sih26135.repository.UserRoleRepository;
import in.gov.sih.sih26135.service.PrivilegedUserSlots;
import in.gov.sih.sih26135.service.UserService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

  private static final Set<String> OFFICER_ROLES = Set.of("state_admin", "district_officer");
  private static final Set<String> CONTROLLED_ROLES = Set.of("super_admin", "state_admin", "district_officer",
      "assessor", "government_admin", "government_officer", "analyst");

  private final UserRepository userRepository;
  private final RefUserStatusRepository refUserStatusRepository;
  private final UserRoleRepository userRoleRepository;
  private final RoleRepository roleRepository;
  private final UserMapper userMapper;
  private final UserRoleMapper userRoleMapper;
  private final PasswordEncoder passwordEncoder;
  private final JdbcTemplate jdbc;

  public UserServiceImpl(
      UserRepository userRepository,
      RefUserStatusRepository refUserStatusRepository,
      UserRoleRepository userRoleRepository,
      RoleRepository roleRepository,
      UserMapper userMapper,
      UserRoleMapper userRoleMapper,
      PasswordEncoder passwordEncoder, JdbcTemplate jdbc) {
    this.userRepository = userRepository;
    this.refUserStatusRepository = refUserStatusRepository;
    this.userRoleRepository = userRoleRepository;
    this.roleRepository = roleRepository;
    this.userMapper = userMapper;
    this.userRoleMapper = userRoleMapper;
    this.passwordEncoder = passwordEncoder;
    this.jdbc = jdbc;
  }

  @Override
  public UserResponse getById(Long id) {
    User user = userRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id"));
    return userMapper.toResponse(user, resolveStatusCode(user.getUserStatusId()));
  }

  @Override
  public UserResponse getByUsername(String username) {
    User user = userRepository.findByUsername(username)
        .orElseThrow(() -> new ResourceNotFoundException("User", "username"));
    return userMapper.toResponse(user, resolveStatusCode(user.getUserStatusId()));
  }

  @Override
  public UserResponse getByEmail(String email) {
    User user = userRepository.findByEmail(email)
        .orElseThrow(() -> new ResourceNotFoundException("User", "email"));
    return userMapper.toResponse(user, resolveStatusCode(user.getUserStatusId()));
  }

  @Override
  public List<UserResponse> getAllUsers() {
    return userRepository.findAll().stream()
        .map(u -> userMapper.toResponse(u, resolveStatusCode(u.getUserStatusId())))
        .toList();
  }

  @Override
  @Transactional
  public UserResponse createUser(CreateUserRequest request, Long actorUserId) {
    if (request == null) {
      throw new BadRequestException("User creation request cannot be null");
    }
    if (request.getUsername() == null || request.getUsername().isBlank()) {
      throw new BadRequestException("Username is required");
    }
    if (request.getEmail() == null || request.getEmail().isBlank()) {
      throw new BadRequestException("Email is required");
    }
    if (request.getPassword() == null || request.getPassword().isBlank()) {
      throw new BadRequestException("Password is required");
    }
    if (request.getPassword().length() < 8) {
      throw new BadRequestException("Password must be at least 8 characters in length");
    }
    if (request.getPassword().length() > 128) {
      throw new BadRequestException("Password cannot exceed 128 characters in length");
    }
    if (request.getUserStatusId() == null) {
      throw new BadRequestException("User status ID is required");
    }

    if (userRepository.existsByUsername(request.getUsername().trim())) {
      throw new ConflictException("Username already exists", "USERNAME_ALREADY_EXISTS");
    }
    if (userRepository.existsByEmail(request.getEmail().trim())) {
      throw new ConflictException("Email already exists", "EMAIL_ALREADY_EXISTS");
    }
    if (!refUserStatusRepository.existsById(request.getUserStatusId())) {
      throw new BadRequestException("Invalid user status ID: status does not exist", "INVALID_USER_STATUS");
    }

    User user = userMapper.toEntity(request);
    user.setUsername(request.getUsername().trim());
    user.setEmail(request.getEmail().trim());
    user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
    user.setPasswordAlgo("argon2id");
    LocalDateTime now = LocalDateTime.now();
    user.setCreatedAt(now);
    user.setUpdatedAt(now);
    user.setCreatedByUserId(actorUserId);

    User saved = userRepository.save(user);
    return userMapper.toResponse(saved, resolveStatusCode(saved.getUserStatusId()));
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public UserResponse updateUser(Long id, UpdateUserRequest request, Long actorUserId) {
    if (request == null) {
      throw new BadRequestException("User update request cannot be null");
    }

    User user = userRepository.findByIdForUpdate(id)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id"));
    var roles = requireManagementAccess(id);
    if (roles.contains("super_admin") || roles.stream().anyMatch(OFFICER_ROLES::contains)) {
      if (changes(request.getStateId(), user.getStateId()) || changes(request.getDistrictId(), user.getDistrictId())
          || changes(request.getTrainingProviderId(), user.getTrainingProviderId()) || changes(request.getEmployerId(), user.getEmployerId())) {
        throw new BadRequestException("An officer’s jurisdiction is set during provisioning.", "IMMUTABLE_OFFICE_SCOPE");
      }
    }

    if (request.getEmail() != null && !request.getEmail().isBlank()) {
      String newEmail = request.getEmail().trim();
      if (!newEmail.equalsIgnoreCase(user.getEmail())) {
        if (userRepository.existsByEmail(newEmail)) {
          throw new ConflictException("Email already exists", "EMAIL_ALREADY_EXISTS");
        }
        user.setEmail(newEmail);
      }
    }

    if (request.getUserStatusId() != null && !request.getUserStatusId().equals(user.getUserStatusId())) {
      if (!refUserStatusRepository.existsById(request.getUserStatusId())) {
        throw new BadRequestException("Invalid user status ID: status does not exist", "INVALID_USER_STATUS");
      }
      if (!Long.valueOf(2L).equals(request.getUserStatusId())) {
        validateSuperAdminProtection(id);
      }
      if (PrivilegedUserSlots.holdsOffice(request.getUserStatusId())
          && !PrivilegedUserSlots.holdsOffice(user.getUserStatusId()) && user.getDeletedAt() == null) {
        for (var role : roles) {
          if (OFFICER_ROLES.contains(role)) {
            PrivilegedUserSlots.requireVacancy(jdbc, role, user.getStateId(), user.getDistrictId(), id);
          }
        }
      }
      if (roles.contains("super_admin") && Long.valueOf(2L).equals(request.getUserStatusId())) {
        lockSuperAdminRole();
        boolean occupied = userRoleRepository.findByRoleId(1L).stream().map(UserRole::getUserId)
            .filter(otherId -> !otherId.equals(id)).map(userRepository::findById).flatMap(java.util.Optional::stream)
            .anyMatch(other -> other.getDeletedAt() == null && PrivilegedUserSlots.holdsOffice(other.getUserStatusId()));
        if (occupied) throw new ConflictException("A Super Admin account is already active or locked.", "SUPER_ADMIN_ALREADY_ASSIGNED");
      }
      user.setUserStatusId(request.getUserStatusId());
    }

    if (request.getOrganizationId() != null) {
      user.setOrganizationId(request.getOrganizationId());
    }
    if (request.getDepartmentId() != null) {
      user.setDepartmentId(request.getDepartmentId());
    }
    if (request.getStateId() != null) {
      user.setStateId(request.getStateId());
    }
    if (request.getDistrictId() != null) {
      user.setDistrictId(request.getDistrictId());
    }
    if (request.getTrainingProviderId() != null) {
      user.setTrainingProviderId(request.getTrainingProviderId());
    }
    if (request.getEmployerId() != null) {
      user.setEmployerId(request.getEmployerId());
    }

    user.setUpdatedAt(LocalDateTime.now());
    User saved = userRepository.save(user);
    return userMapper.toResponse(saved, resolveStatusCode(saved.getUserStatusId()));
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void deleteUser(Long id, Long actorUserId) {
    User user = userRepository.findByIdForUpdate(id)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id"));

    requireManagementAccess(id);
    validateSuperAdminProtection(id);

    LocalDateTime now = LocalDateTime.now();
    user.setDeletedAt(now);
    user.setUpdatedAt(now);
    userRepository.save(user);
  }

  @Override
  @Transactional
  public UserRoleResponse assignRole(Long userId, AssignUserRoleRequest request, Long actorUserId) {
    if (request == null || request.getRoleId() == null) {
      throw new BadRequestException("Role ID is required for assignment");
    }

    if (!userRepository.existsById(userId)) {
      throw new ResourceNotFoundException("User", "id");
    }

    Role role = roleRepository.findById(request.getRoleId())
        .orElseThrow(() -> new ResourceNotFoundException("Role", "id"));
    requireManagementAccess(userId);
    if (CONTROLLED_ROLES.contains(role.getRoleCode().toLowerCase(Locale.ROOT))) {
      throw new AccessDeniedException("This role is managed through privileged account provisioning.");
    }

    if (userRoleRepository.existsByUserIdAndRoleId(userId, request.getRoleId())) {
      throw new ConflictException("Role already assigned to user", "ROLE_ALREADY_ASSIGNED");
    }

    UserRole userRole = new UserRole(userId, request.getRoleId(), actorUserId);
    userRole.setAssignedAt(LocalDateTime.now());
    UserRole saved = userRoleRepository.save(userRole);

    return userRoleMapper.toResponse(saved, role);
  }

  @Override
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void removeRole(Long userId, Long roleId, Long actorUserId) {
    userRepository.findByIdForUpdate(userId).orElseThrow(() -> new ResourceNotFoundException("User", "id"));
    if (!roleRepository.existsById(roleId)) {
      throw new ResourceNotFoundException("Role", "id");
    }

    requireManagementAccess(userId);
    if (Long.valueOf(1L).equals(roleId)) {
      validateSuperAdminProtection(userId);
    }

    UserRoleId userRoleId = new UserRoleId(userId, roleId);
    if (!userRoleRepository.existsById(userRoleId)) {
      throw new ResourceNotFoundException("UserRole assignment", "userId and roleId");
    }

    userRoleRepository.deleteById(userRoleId);
  }

  @Override
  public List<UserRoleResponse> getUserRoles(Long userId) {
    if (!userRepository.existsById(userId)) {
      throw new ResourceNotFoundException("User", "id");
    }

    List<UserRole> assignments = userRoleRepository.findByUserId(userId);
    return assignments.stream()
        .map(ur -> {
          Role role = roleRepository.findById(ur.getRoleId()).orElse(null);
          return userRoleMapper.toResponse(ur, role);
        })
        .toList();
  }

  private void validateSuperAdminProtection(Long targetUserId) {
    boolean isSuperAdmin = userRoleRepository.existsByUserIdAndRoleId(targetUserId, 1L);
    if (!isSuperAdmin) {
      return;
    }
    lockSuperAdminRole();
    List<UserRole> superAdminRoles = userRoleRepository.findByRoleId(1L);
    long activeSuperAdminCount = superAdminRoles.stream()
        .map(ur -> userRepository.findById(ur.getUserId()).orElse(null))
        .filter(u -> u != null && u.getDeletedAt() == null && Long.valueOf(2L).equals(u.getUserStatusId()))
        .count();

    if (activeSuperAdminCount <= 1) {
      throw new IllegalStateException("Cannot delete, deactivate, or unassign the last remaining active Super Admin account");
    }
  }

  private void lockSuperAdminRole() {
    roleRepository.findByIdForUpdate(1L).orElseThrow(() -> new ResourceNotFoundException("Super Admin role", "id"));
  }

  private List<String> requireManagementAccess(Long userId) {
    var roles = jdbc.queryForList("""
        SELECT LOWER(r.role_code) FROM user_roles ur JOIN roles r USING (role_id) WHERE ur.user_id=?
        """, String.class, userId);
    if (roles.stream().anyMatch(CONTROLLED_ROLES::contains)) {
      var auth = SecurityContextHolder.getContext().getAuthentication();
      if (auth == null || auth.getAuthorities().stream().noneMatch(a -> "ROLE_super_admin".equals(a.getAuthority()))) {
        throw new AccessDeniedException("Only the Super Admin may manage privileged account assignments.");
      }
    }
    return roles;
  }

  private static boolean changes(Long requested, Long current) {
    return requested != null && !Objects.equals(requested, current);
  }

  private String resolveStatusCode(Long userStatusId) {
    if (userStatusId == null) {
      return null;
    }
    return refUserStatusRepository.findById(userStatusId)
        .map(RefUserStatus::getStatusCode)
        .orElse(null);
  }
}
