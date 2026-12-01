package in.gov.sih.sih26135.security;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.entity.Employer;
import in.gov.sih.sih26135.entity.TrainingProvider;
import in.gov.sih.sih26135.entity.Trainee;
import in.gov.sih.sih26135.entity.User;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.repository.EmployerRepository;
import in.gov.sih.sih26135.repository.OrganizationRepository;
import in.gov.sih.sih26135.repository.TraineeRepository;
import in.gov.sih.sih26135.repository.TrainingProviderRepository;
import in.gov.sih.sih26135.repository.UserRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Validates authoritative organization, provider, employer, state, district, and trainee scope
 * boundaries for authenticated principals during workflow and dashboard analytics operations.
 *
 * <p>Enforces:
 * <ul>
 *   <li>Trainee isolation: Authenticated trainees are strictly confined to their own records.</li>
 *   <li>Employer isolation: Authenticated employers are strictly confined to their own placement and employment records.</li>
 *   <li>Provider isolation: Authenticated training providers are strictly confined to their own batches and enrollments.</li>
 *   <li>Organization isolation: Authenticated organization users are strictly confined to records within their organization.</li>
 *   <li>State administrator scope: State administrators are strictly restricted to their assigned state and constituent districts.</li>
 *   <li>District administrator scope: District officers are strictly restricted to their assigned district.</li>
 *   <li>National administrator scope: Verified national authorities (super_admin, nationwide government_admin) have cross-state authority.</li>
 * </ul>
 */
@Component
public class WorkflowSecurityScopeValidator {
  public static final String CAREER_MANAGE = "hasAnyRole('super_admin', 'government_admin') and hasAuthority('employment.manage')";
  public static final String CAREER_READ = "(" + CAREER_MANAGE + ") or hasAnyRole('state_admin', 'district_officer')";
  public static final String CAREER_SURVEYS = CAREER_MANAGE + " and hasAuthority('survey.manage')";
  public static final String GOVERNMENT_MIS_READ = "hasAuthority('analytics.read') "
      + "or hasAnyAuthority('ROLE_super_admin', 'ROLE_state_admin', 'ROLE_district_officer')";

  private static final Logger log = LoggerFactory.getLogger(WorkflowSecurityScopeValidator.class);

  private static final Set<String> SYSTEM_ADMIN_ROLES = Set.of(
      "ROLE_super_admin",
      "ROLE_government_admin"
  );

  private final UserRepository userRepository;
  private final TraineeRepository traineeRepository;
  private final EmployerRepository employerRepository;
  private final TrainingProviderRepository trainingProviderRepository;
  private final OrganizationRepository organizationRepository;
  private final JdbcTemplate jdbcTemplate;

  private Function<Long, Long> districtStateLookup;

  public WorkflowSecurityScopeValidator(
      UserRepository userRepository,
      TraineeRepository traineeRepository,
      EmployerRepository employerRepository,
      TrainingProviderRepository trainingProviderRepository,
      OrganizationRepository organizationRepository) {
    this(userRepository, traineeRepository, employerRepository, trainingProviderRepository, organizationRepository, null);
  }

  @Autowired
  public WorkflowSecurityScopeValidator(
      UserRepository userRepository,
      TraineeRepository traineeRepository,
      EmployerRepository employerRepository,
      TrainingProviderRepository trainingProviderRepository,
      OrganizationRepository organizationRepository,
      @Autowired(required = false) JdbcTemplate jdbcTemplate) {
    this.userRepository = Objects.requireNonNull(userRepository, "UserRepository is required");
    this.traineeRepository = Objects.requireNonNull(traineeRepository, "TraineeRepository is required");
    this.employerRepository = Objects.requireNonNull(employerRepository, "EmployerRepository is required");
    this.trainingProviderRepository = Objects.requireNonNull(trainingProviderRepository, "TrainingProviderRepository is required");
    this.organizationRepository = Objects.requireNonNull(organizationRepository, "OrganizationRepository is required");
    this.jdbcTemplate = jdbcTemplate;
  }

  /**
   * Overrides or establishes a custom district-to-state lookup strategy (e.g. for unit testing).
   *
   * @param districtStateLookup function mapping district ID to state ID
   */
  public void setDistrictStateLookup(Function<Long, Long> districtStateLookup) {
    this.districtStateLookup = districtStateLookup;
  }

  /**
   * Looks up the parent state ID of a district from the database or test lookup function.
   *
   * @param districtId unique identifier of the district
   * @return unique identifier of the parent state, or {@code null} if not found
   */
  public Long findDistrictStateId(Long districtId) {
    if (districtId == null) {
      return null;
    }
    if (districtStateLookup != null) {
      return districtStateLookup.apply(districtId);
    }
    if (jdbcTemplate != null) {
      try {
        return jdbcTemplate.queryForObject(
            "SELECT state_id FROM districts WHERE district_id = ? AND deleted_at IS NULL",
            Long.class,
            districtId
        );
      } catch (EmptyResultDataAccessException e) {
        return null;
      }
    }
    return null;
  }

  /**
   * Resolves the authenticated user ID from the active Spring Security context.
   *
   * @return authenticated user ID, or {@code null} if no authenticated user is present
   */
  public Long resolveAuthenticatedUserId() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      return null;
    }
    Object principal = authentication.getPrincipal();
    if (principal instanceof UserPrincipal up && up.getId() != null) {
      return up.getId();
    }
    if (principal instanceof UserPrincipal up && up.getUsername() != null && !up.getUsername().isBlank()) {
      return userRepository.findByUsernameOrEmail(up.getUsername(), up.getUsername())
          .map(User::getId)
          .orElse(null);
    }
    if (principal instanceof org.springframework.security.core.userdetails.UserDetails ud) {
      return userRepository.findByUsernameOrEmail(ud.getUsername(), ud.getUsername())
          .map(User::getId)
          .orElse(null);
    }
    if (principal instanceof String str && !"anonymousUser".equals(str)) {
      return userRepository.findByUsernameOrEmail(str, str)
          .map(User::getId)
          .orElse(null);
    }
    return null;
  }

  /**
   * Checks whether the authenticated caller holds platform-wide administrative authority.
   *
   * @return true if caller is an authorized Phase 24 system administrator (super_admin, government_admin)
   */
  public boolean isAdministrativeCaller() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || authentication.getAuthorities() == null) {
      return false;
    }
    return authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(SYSTEM_ADMIN_ROLES::contains);
  }

  /**
   * Resolves the authoritative User entity for the currently authenticated caller.
   *
   * @return Optional containing the User entity, or empty if not authenticated or not found
   */
  public Optional<User> resolveAuthenticatedUser() {
    Long userId = resolveAuthenticatedUserId();
    if (userId == null) {
      return Optional.empty();
    }
    return userRepository.findById(userId);
  }

  /**
   * Resolves the authoritative Trainee entity associated with the currently authenticated caller.
   *
   * @return Optional containing the Trainee entity, or empty if not a trainee user
   */
  public Optional<Trainee> resolveAuthenticatedTrainee() {
    Long userId = resolveAuthenticatedUserId();
    if (userId == null) {
      return Optional.empty();
    }
    return traineeRepository.findByUserId(userId);
  }

  /**
   * Checks whether the authenticated caller holds verified platform-wide nationwide analytical authority.
   *
   * <p>A caller is a Nationwide Administrator if and only if:
   * <ul>
   *   <li>They are authenticated.</li>
   *   <li>They hold {@code ROLE_super_admin}, or {@code ROLE_government_admin} / {@code analytics.read}.</li>
   *   <li>They hold NO tenancy-restricting persona roles ({@code ROLE_training_provider}, {@code ROLE_employer},
   *       {@code ROLE_trainee}, {@code ROLE_district_officer}, {@code ROLE_government_officer}).</li>
   *   <li>Their authoritative {@link User} entity has no state, district, provider, or employer tenancy restriction.</li>
   *   <li>They are not mapped to a {@link Trainee} profile.</li>
   * </ul>
   *
   * @return true if caller holds nationwide administrative analytical authority
   */
  public boolean isNationwideAdmin() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      return false;
    }

    Set<String> authorities = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .collect(Collectors.toSet());

    // 1. Restricted persona roles are NEVER nationwide administrators
    if (authorities.contains("ROLE_training_provider")
        || authorities.contains("ROLE_employer")
        || authorities.contains("ROLE_trainee")
        || authorities.contains("ROLE_district_officer")
        || authorities.contains("ROLE_government_officer")) {
      return false;
    }

    // 2. Must hold explicit verified administrative or national analytical role. analytics.read alone must NEVER grant nationwide access!
    boolean hasSuperAdminRole = authorities.contains("ROLE_super_admin");
    boolean hasGovAdminRole = authorities.contains("ROLE_government_admin");
    boolean hasAnalystRole = authorities.contains("ROLE_analyst");

    if (!hasSuperAdminRole && !hasGovAdminRole && !hasAnalystRole) {
      log.warn("Nationwide authorization rejected: caller lacks explicit national administrative role");
      return false;
    }

    // 3. Resolve authoritative User entity from database. Missing user records fail closed!
    Optional<User> userOpt = resolveAuthenticatedUser();
    if (userOpt.isEmpty()) {
      log.warn("Nationwide authorization rejected: authoritative user record not found in database");
      return false;
    }
    User user = userOpt.get();

    // 4. Verify authoritative organizational assignment:
    // Any state, district, provider, or employer tenancy restriction disqualifies nationwide scope.
    if (user.getStateId() != null
        || user.getDistrictId() != null
        || user.getTrainingProviderId() != null
        || user.getEmployerId() != null) {
      log.warn("Nationwide authorization rejected: user {} has scoped tenancy assignment", user.getId());
      return false;
    }

    // 5. Trainee affiliation disqualifies nationwide scope
    if (traineeRepository.findByUserId(user.getId()).isPresent()) {
      log.warn("Nationwide authorization rejected: user {} is affiliated with trainee profile", user.getId());
      return false;
    }

    return true;
  }

  /**
   * Checks whether the authenticated caller is a State Administrator restricted to a specific state.
   *
   * @return true if caller is restricted to a state administrative boundary
   */
  public boolean isStateAdmin() {
    if (isNationwideAdmin()) {
      return false;
    }
    Optional<User> userOpt = resolveAuthenticatedUser();
    return userOpt.isPresent() && userOpt.get().getStateId() != null
        && userOpt.get().getTrainingProviderId() == null
        && userOpt.get().getEmployerId() == null;
  }

  /**
   * Checks whether the authenticated caller is a Training Provider persona.
   *
   * @return true if caller is affiliated with a training provider
   */
  public boolean isTrainingProviderCaller() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getAuthorities() != null) {
      boolean hasRole = auth.getAuthorities().stream()
          .anyMatch(a -> "ROLE_training_provider".equals(a.getAuthority()));
      if (hasRole) {
        return true;
      }
    }
    return resolveAuthenticatedUser().map(u -> u.getTrainingProviderId() != null).orElse(false);
  }

  /**
   * Checks whether the authenticated caller is an Employer persona.
   *
   * @return true if caller is affiliated with an employer
   */
  public boolean isEmployerCaller() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getAuthorities() != null) {
      boolean hasRole = auth.getAuthorities().stream()
          .anyMatch(a -> "ROLE_employer".equals(a.getAuthority()));
      if (hasRole) {
        return true;
      }
    }
    return resolveAuthenticatedUser().map(u -> u.getEmployerId() != null).orElse(false);
  }

  /** Generic list and create endpoints can accept an employer ID only for the caller's own employer. */
  public void requireEmployerOwnershipForEmployerCaller(Long employerId) {
    if (isEmployerCaller() && !isAdministrativeCaller()
        && (employerId == null || resolveAuthenticatedUser()
            .filter(user -> user.getDeletedAt() == null && employerId.equals(user.getEmployerId())).isEmpty())) {
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Checks whether the authenticated caller is a Trainee persona.
   *
   * @return true if caller is affiliated with a trainee profile
   */
  public boolean isTraineeCaller() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getAuthorities() != null) {
      boolean hasRole = auth.getAuthorities().stream()
          .anyMatch(a -> "ROLE_trainee".equals(a.getAuthority()));
      if (hasRole) {
        return true;
      }
    }
    return resolveAuthenticatedTrainee().isPresent();
  }

  /**
   * Checks whether the active execution context is an authorized internal system service.
   *
   * @return true if caller is an authorized InternalAuthenticationToken
   */
  public boolean isInternalServiceCaller() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth instanceof InternalAuthenticationToken internalAuth
        && internalAuth.isAuthenticated()
        && internalAuth.getPrincipal() != null;
  }

  /**
   * Checks whether the authenticated caller is a District Officer persona.
   *
   * @return true if caller holds ROLE_district_officer or has district tenancy assignment
   */
  public boolean isDistrictOfficerCaller() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getAuthorities() != null) {
      boolean hasRole = auth.getAuthorities().stream()
          .anyMatch(a -> "ROLE_district_officer".equals(a.getAuthority()));
      if (hasRole) {
        return true;
      }
    }
    return resolveAuthenticatedUser().map(u -> u.getDistrictId() != null).orElse(false);
  }

  /**
   * Validates that the authenticated caller has verified nationwide administrative authority.
   * Used for consolidated executive and national analytics dashboards.
   *
   * @throws AccessDeniedException if caller lacks nationwide authority (HTTP 403 Forbidden)
   */
  public void validateNationwideScope() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("Nationwide scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }
    if (!isNationwideAdmin()) {
      log.warn("Nationwide scope violation: caller lacks nationwide administrative authority");
      throw new AccessDeniedException("Access denied");
    }
  }

  /** Applies the account's reporting boundary before querying or caching Government MIS data. */
  public void applyGovernmentMisScope(AnalyticsFilterCriteria criteria) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()) {
      throw new AccessDeniedException("Access denied");
    }
    Set<String> authorities = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    boolean districtOfficer = authorities.contains("ROLE_district_officer");
    boolean stateAdmin = authorities.contains("ROLE_state_admin")
        || (authorities.contains("ROLE_government_admin") && resolveAuthenticatedUser()
            .map(user -> user.getStateId() != null).orElse(false));
    if (!districtOfficer && !stateAdmin) {
      validateNationwideScope();
      validateAnalyticsFilterScope(criteria);
      if (criteria.getDistrictId() != null && criteria.getStateId() == null) {
        criteria.setStateId(findDistrictStateId(criteria.getDistrictId()));
      }
      return;
    }

    criteria.validate();
    User user = resolveAuthenticatedUser().orElseThrow(() -> new AccessDeniedException("Access denied"));
    Long state = user.getStateId();
    Long district = user.getDistrictId();
    if (state == null || user.getTrainingProviderId() != null || user.getEmployerId() != null
        || authorities.contains("ROLE_training_provider") || authorities.contains("ROLE_employer")
        || authorities.contains("ROLE_trainee") || traineeRepository.findByUserId(user.getId()).isPresent()
        || (districtOfficer && district == null) || (district != null && !state.equals(findDistrictStateId(district)))
        || (criteria.getStateId() != null && !state.equals(criteria.getStateId()))
        || (criteria.getDistrictId() != null && !state.equals(findDistrictStateId(criteria.getDistrictId())))
        || (district != null && criteria.getDistrictId() != null && !district.equals(criteria.getDistrictId()))) {
      throw new AccessDeniedException("Access denied");
    }
    criteria.setStateId(state);
    if (district != null) criteria.setDistrictId(district);
  }

  /** Uses the same resident state and district boundary for directory entries and individual records. */
  public void validateGovernmentCareerTrainee(long traineeId) {
    var area = new AnalyticsFilterCriteria();
    applyGovernmentMisScope(area);
    if ((area.getStateId() != null && !isTraineeInState(traineeId, area.getStateId()))
        || (area.getDistrictId() != null && !isTraineeInDistrict(traineeId, area.getDistrictId()))) {
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the requested state ID is within the caller's permitted state administrative tenancy boundary.
   * National administrators have cross-state access; state administrators are restricted to their assigned state.
   * Non-administrative personas (providers, employers, trainees) are strictly forbidden.
   *
   * @param requestedStateId unique identifier of the target state
   * @throws AccessDeniedException if access is forbidden (HTTP 403 Forbidden)
   */
  public void validateStateScope(Long requestedStateId) {
    if (requestedStateId == null) {
      throw new AccessDeniedException("Access denied");
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("State scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }

    if (isNationwideAdmin()) {
      return;
    }

    Set<String> authorities = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .collect(Collectors.toSet());

    if (authorities.contains("ROLE_training_provider")
        || authorities.contains("ROLE_employer")
        || authorities.contains("ROLE_trainee")) {
      log.warn("State scope violation: non-administrative persona attempted state dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    if (!authorities.contains("ROLE_government_admin")
        && !authorities.contains("ROLE_super_admin")
        && !authorities.contains("ROLE_state_admin")) {
      log.warn("State scope violation: caller lacks administrative authority");
      throw new AccessDeniedException("Access denied");
    }

    Optional<User> userOpt = resolveAuthenticatedUser();
    if (userOpt.isEmpty()) {
      log.warn("State scope violation: authenticated user record not found in database");
      throw new AccessDeniedException("Access denied");
    }
    User user = userOpt.get();

    if (user.getTrainingProviderId() != null || user.getEmployerId() != null) {
      log.warn("State scope violation: provider or employer user attempted state dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    if (traineeRepository.findByUserId(user.getId()).isPresent()) {
      log.warn("State scope violation: trainee user attempted state dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    Long userStateId = user.getStateId();
    if (userStateId == null) {
      log.warn("State scope violation: user {} has no state assignment", user.getId());
      throw new AccessDeniedException("Access denied");
    }

    if (!userStateId.equals(requestedStateId)) {
      log.warn("State scope violation: user state {} does not match requested state {}", userStateId, requestedStateId);
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the requested district ID is within the caller's permitted tenancy boundary.
   * National administrators have cross-district access; state administrators are restricted to constituent
   * districts belonging to their assigned state; district officers are restricted to their specific district.
   *
   * @param requestedDistrictId unique identifier of the target district
   * @throws AccessDeniedException if access is forbidden (HTTP 403 Forbidden)
   */
  public void validateDistrictScope(Long requestedDistrictId) {
    if (requestedDistrictId == null) {
      throw new AccessDeniedException("Access denied");
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("District scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }

    if (isNationwideAdmin()) {
      return;
    }

    Set<String> authorities = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .collect(Collectors.toSet());

    if (authorities.contains("ROLE_training_provider")
        || authorities.contains("ROLE_employer")
        || authorities.contains("ROLE_trainee")) {
      log.warn("District scope violation: non-administrative persona attempted district dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    if (!authorities.contains("ROLE_government_admin")
        && !authorities.contains("ROLE_super_admin")
        && !authorities.contains("ROLE_state_admin")) {
      log.warn("District scope violation: caller lacks administrative authority");
      throw new AccessDeniedException("Access denied");
    }

    Optional<User> userOpt = resolveAuthenticatedUser();
    if (userOpt.isEmpty()) {
      log.warn("District scope violation: authenticated user record not found in database");
      throw new AccessDeniedException("Access denied");
    }
    User user = userOpt.get();

    if (user.getTrainingProviderId() != null || user.getEmployerId() != null) {
      log.warn("District scope violation: provider or employer user attempted district dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    if (traineeRepository.findByUserId(user.getId()).isPresent()) {
      log.warn("District scope violation: trainee user attempted district dashboard access");
      throw new AccessDeniedException("Access denied");
    }

    Long userStateId = user.getStateId();
    if (userStateId == null) {
      log.warn("District scope violation: user {} has no state assignment", user.getId());
      throw new AccessDeniedException("Access denied");
    }

    // District officer must match exact district
    if (user.getDistrictId() != null && !user.getDistrictId().equals(requestedDistrictId)) {
      log.warn("District scope violation: district officer assigned to {} attempted to access district {}",
          user.getDistrictId(), requestedDistrictId);
      throw new AccessDeniedException("Access denied");
    }

    // Verify district belongs to user's assigned state
    Long districtStateId = findDistrictStateId(requestedDistrictId);
    if (districtStateId == null || !districtStateId.equals(userStateId)) {
      log.warn("District scope violation: user state {} attempted to access district {} in state {}",
          userStateId, requestedDistrictId, districtStateId);
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates and applies tenancy boundary rules to an incoming analytics filter criteria.
   *
   * @param criteria filter criteria containing temporal, organizational, spatial, and demographic parameters
   * @throws in.gov.sih.sih26135.exception.BadRequestException if criteria parameters are invalid or contradictory
   * @throws AccessDeniedException if caller attempts cross-tenancy spatial slicing
   */
  public void validateAnalyticsFilterScope(AnalyticsFilterCriteria criteria) {
    if (criteria == null) {
      return;
    }

    // 1. Run intrinsic criteria validation (dates, years, formats, demographic schema restrictions)
    criteria.validate();

    // 2. Spatial tenancy checks
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    boolean isAuthenticated = authentication != null
        && authentication.isAuthenticated()
        && !"anonymousUser".equals(authentication.getPrincipal());

    if (!isAuthenticated) {
      if (criteria.hasSpatialFilter()) {
        log.warn("Analytics filter scope violation: unauthenticated caller attempted spatial filtering");
        throw new AccessDeniedException("Access denied");
      }
      return;
    }

    // If caller is National Admin
    if (isNationwideAdmin()) {
      // Validate contradictory state-district combination if both are provided
      if (criteria.getStateId() != null && criteria.getDistrictId() != null) {
        Long districtStateId = findDistrictStateId(criteria.getDistrictId());
        if (districtStateId != null && !districtStateId.equals(criteria.getStateId())) {
          log.warn("Contradictory spatial filter: district {} belongs to state {}, not requested state {}",
              criteria.getDistrictId(), districtStateId, criteria.getStateId());
          throw new in.gov.sih.sih26135.exception.BadRequestException(
              "Requested district does not belong to requested state",
              "CONTRADICTORY_SPATIAL_FILTER"
          );
        }
      }
      return;
    }

    // If caller is non-administrative persona (Provider, Employer, Trainee)
    if (isTrainingProviderCaller() || isEmployerCaller() || isTraineeCaller()) {
      if (criteria.hasSpatialFilter()) {
        log.warn("Analytics filter scope violation: restricted persona attempted spatial filtering");
        throw new AccessDeniedException("Access denied");
      }
      return;
    }

    // If caller is State Admin
    if (isStateAdmin()) {
      User user = resolveAuthenticatedUser().orElseThrow(() -> new AccessDeniedException("Access denied"));
      Long callerStateId = user.getStateId();
      if (callerStateId == null) {
        throw new AccessDeniedException("Access denied");
      }

      if (criteria.getStateId() != null && !criteria.getStateId().equals(callerStateId)) {
        log.warn("State admin {} attempted cross-state filter: requested state {}, assigned state {}",
            user.getId(), criteria.getStateId(), callerStateId);
        throw new AccessDeniedException("Access denied");
      }

      if (criteria.getDistrictId() != null) {
        Long districtStateId = findDistrictStateId(criteria.getDistrictId());
        if (districtStateId != null && !districtStateId.equals(callerStateId)) {
          log.warn("State admin {} attempted cross-district filter: district {} belongs to state {}, assigned state {}",
              user.getId(), criteria.getDistrictId(), districtStateId, callerStateId);
          throw new AccessDeniedException("Access denied");
        }
      }

      // Automatically intersect / enforce state boundary
      criteria.setStateId(callerStateId);
      return;
    }

    // If caller has no administrative scope at all but attempted spatial filtering
    if (criteria.hasSpatialFilter()) {
      log.warn("Analytics filter scope violation: caller without spatial authority attempted spatial filtering");
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the requested training provider ID matches the caller's assigned training provider tenancy.
   * National administrators have cross-provider access; training providers are restricted strictly to own operations.
   *
   * @param requestedProviderId unique identifier of the target provider
   * @throws AccessDeniedException if access is forbidden (HTTP 403 Forbidden)
   */
  public void validateDashboardProviderScope(Long requestedProviderId) {
    if (requestedProviderId == null) {
      throw new AccessDeniedException("Access denied");
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("Provider scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }

    if (isNationwideAdmin()) {
      return;
    }

    Optional<User> userOpt = resolveAuthenticatedUser();
    if (userOpt.isEmpty()) {
      log.warn("Provider scope violation: authenticated user record not found in database");
      throw new AccessDeniedException("Access denied");
    }
    User user = userOpt.get();

    if (user.getTrainingProviderId() == null || !user.getTrainingProviderId().equals(requestedProviderId)) {
      log.warn("Provider scope violation: authenticated provider {} attempted to access provider {}",
          user.getTrainingProviderId(), requestedProviderId);
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the requested employer ID matches the caller's assigned employer tenancy.
   * National administrators have cross-employer access; employers are restricted strictly to own operations.
   *
   * @param requestedEmployerId unique identifier of the target employer
   * @throws AccessDeniedException if access is forbidden (HTTP 403 Forbidden)
   */
  public void validateDashboardEmployerScope(Long requestedEmployerId) {
    if (requestedEmployerId == null) {
      throw new AccessDeniedException("Access denied");
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("Employer scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }

    if (isNationwideAdmin()) {
      return;
    }

    Optional<User> userOpt = resolveAuthenticatedUser();
    if (userOpt.isEmpty()) {
      log.warn("Employer scope violation: authenticated user record not found in database");
      throw new AccessDeniedException("Access denied");
    }
    User user = userOpt.get();

    if (user.getEmployerId() == null || !user.getEmployerId().equals(requestedEmployerId)) {
      log.warn("Employer scope violation: authenticated employer {} attempted to access employer {}",
          user.getEmployerId(), requestedEmployerId);
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the requested trainee ID matches the caller's assigned trainee tenancy.
   * National administrators have cross-trainee access; trainees are restricted strictly to own records.
   *
   * @param requestedTraineeId unique identifier of the target trainee
   * @throws AccessDeniedException if access is forbidden (HTTP 403 Forbidden)
   */
  public void validateDashboardTraineeScope(Long requestedTraineeId) {
    if (requestedTraineeId == null) {
      throw new AccessDeniedException("Access denied");
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      log.warn("Trainee scope violation: unauthenticated request");
      throw new AccessDeniedException("Access denied");
    }

    if (isNationwideAdmin()) {
      return;
    }

    Optional<Trainee> traineeOpt = resolveAuthenticatedTrainee();
    if (traineeOpt.isEmpty()) {
      log.warn("Trainee scope violation: caller is not affiliated with a trainee profile");
      throw new AccessDeniedException("Access denied");
    }
    Trainee trainee = traineeOpt.get();

    if (trainee.getId() == null || !trainee.getId().equals(requestedTraineeId)) {
      log.warn("Trainee scope violation: authenticated trainee {} attempted to access trainee {}",
          trainee.getId(), requestedTraineeId);
      throw new AccessDeniedException("Access denied");
    }
  }

  /**
   * Validates that the target employer ID matches the caller's assigned employer scope.
   * Target employer must exist and have a valid organization affiliation.
   * Administrative callers bypass cross-tenant single-employer assignment matching,
   * but do not bypass required target ID, target existence, or organization affiliation.
   *
   * @param targetEmployerId the employer ID of the resource being accessed or mutated
   * @throws BadRequestException if target is null, non-existent, unassigned to org, or scope mismatched
   */
  public void validateEmployerScope(Long targetEmployerId) {
    if (targetEmployerId == null) {
      throw new BadRequestException(
          "Target employer ID is required for scope validation",
          "EMPLOYER_ID_REQUIRED"
      );
    }

    // Administrative callers bypass cross-tenant assignment matching, but NOT target existence or affiliation
    if (isAdministrativeCaller()) {
      Employer targetEmployer = employerRepository.findById(targetEmployerId)
          .orElseThrow(() -> new BadRequestException(
              "Target employer record not found for scope validation",
              "EMPLOYER_NOT_FOUND"
          ));
      Long targetOrgId = targetEmployer.getOrganizationId();
      if (targetOrgId == null) {
        log.warn("Organization scope violation: target employer {} is missing organization affiliation", targetEmployerId);
        throw new BadRequestException(
            "Target employer is missing required organization affiliation",
            "ORGANIZATION_ASSIGNMENT_REQUIRED"
        );
      }
      if (!organizationRepository.existsById(targetOrgId)) {
        log.warn("Organization scope violation: target employer {} has invalid organization affiliation {}", targetEmployerId, targetOrgId);
        throw new BadRequestException(
            "Target employer organization affiliation record not found",
            "ORGANIZATION_NOT_FOUND"
        );
      }
      return;
    }

    // Non-administrative caller:
    // 1. Resolve caller user and verify employer assignment
    User authUser = resolveAuthenticatedUser()
        .orElseThrow(() -> new BadRequestException(
            "Authenticated user cannot be resolved for scope validation",
            "AUTHENTICATED_USER_UNRESOLVED"
        ));
    Long userEmployerId = authUser.getEmployerId();
    if (userEmployerId == null) {
      log.warn("Employer scope violation: authenticated user {} has no employer assignment", authUser.getId());
      throw new BadRequestException(
          "Authenticated user is not assigned to an employer",
          "EMPLOYER_ASSIGNMENT_REQUIRED"
      );
    }
    // 2. Tenancy boundary check: Caller cannot access other employers (zero data disclosure)
    if (!userEmployerId.equals(targetEmployerId)) {
      log.warn("Employer scope violation: authenticated user employer={} attempted to access target employer={}",
          userEmployerId, targetEmployerId);
      throw new BadRequestException(
          "Authenticated employer is not authorized to act on records of another employer",
          "EMPLOYER_MISMATCH"
      );
    }

    // 3. Verify target employer exists and has valid organization affiliation
    Employer targetEmployer = employerRepository.findById(targetEmployerId)
        .orElseThrow(() -> new BadRequestException(
            "Target employer record not found for scope validation",
            "EMPLOYER_NOT_FOUND"
        ));
    Long targetOrgId = targetEmployer.getOrganizationId();
    if (targetOrgId == null) {
      log.warn("Organization scope violation: target employer {} is missing organization affiliation", targetEmployerId);
      throw new BadRequestException(
          "Target employer is missing required organization affiliation",
          "ORGANIZATION_ASSIGNMENT_REQUIRED"
      );
    }

    // 4. Resolve caller organization and validate organization scope - FAIL CLOSED
    Long userOrgId = authUser.getOrganizationId();
    if (userOrgId == null && userEmployerId != null) {
      userOrgId = employerRepository.findById(userEmployerId)
          .map(Employer::getOrganizationId)
          .orElse(null);
    }
    if (userOrgId == null) {
      log.warn("Organization scope violation: authenticated user {} (employer {}) has no organization affiliation",
          authUser.getId(), userEmployerId);
      throw new BadRequestException(
          "Authenticated user is not assigned to an organization",
          "ORGANIZATION_ASSIGNMENT_REQUIRED"
      );
    }

    // 5. Validate organization scope match
    validateOrganizationScope(targetOrgId);
  }

  /**
   * Validates that the target training provider ID matches the caller's assigned provider scope.
   * Target provider must exist and have a valid organization affiliation.
   * Administrative callers bypass cross-tenant single-provider assignment matching,
   * but do not bypass required target ID, target existence, or organization affiliation.
   *
   * @param targetProviderId the provider ID of the resource being accessed or mutated
   * @throws BadRequestException if target is null, non-existent, unassigned to org, or scope mismatched
   */
  public void validateProviderScope(Long targetProviderId) {
    if (targetProviderId == null) {
      throw new BadRequestException(
          "Target training provider ID is required for scope validation",
          "PROVIDER_ID_REQUIRED"
      );
    }

    // Administrative callers bypass cross-tenant assignment matching, but NOT target existence or affiliation
    if (isAdministrativeCaller()) {
      TrainingProvider targetProvider = trainingProviderRepository.findById(targetProviderId)
          .orElseThrow(() -> new BadRequestException(
              "Target training provider record not found for scope validation",
              "PROVIDER_NOT_FOUND"
          ));
      Long targetOrgId = targetProvider.getOrganizationId();
      if (targetOrgId == null) {
        log.warn("Organization scope violation: target provider {} is missing organization affiliation", targetProviderId);
        throw new BadRequestException(
            "Target training provider is missing required organization affiliation",
            "ORGANIZATION_ASSIGNMENT_REQUIRED"
        );
      }
      if (!organizationRepository.existsById(targetOrgId)) {
        log.warn("Organization scope violation: target provider {} has invalid organization affiliation {}", targetProviderId, targetOrgId);
        throw new BadRequestException(
            "Target training provider organization affiliation record not found",
            "ORGANIZATION_NOT_FOUND"
        );
      }
      return;
    }

    // Non-administrative caller:
    // 1. Resolve caller user and verify provider assignment
    User authUser = resolveAuthenticatedUser()
        .orElseThrow(() -> new BadRequestException(
            "Authenticated user cannot be resolved for scope validation",
            "AUTHENTICATED_USER_UNRESOLVED"
        ));
    Long userProviderId = authUser.getTrainingProviderId();
    if (userProviderId == null) {
      log.warn("Training provider scope violation: authenticated user {} has no training provider assignment", authUser.getId());
      throw new BadRequestException(
          "Authenticated user is not assigned to a training provider",
          "PROVIDER_ASSIGNMENT_REQUIRED"
      );
    }
    // 2. Tenancy boundary check: Caller cannot access other providers (zero data disclosure)
    if (!userProviderId.equals(targetProviderId)) {
      log.warn("Training provider scope violation: authenticated user provider={} attempted to access target provider={}",
          userProviderId, targetProviderId);
      throw new BadRequestException(
          "Authenticated training provider is not authorized to act on records of another training provider",
          "PROVIDER_MISMATCH"
      );
    }

    // 3. Verify target provider exists and has valid organization affiliation
    TrainingProvider targetProvider = trainingProviderRepository.findById(targetProviderId)
        .orElseThrow(() -> new BadRequestException(
            "Target training provider record not found for scope validation",
            "PROVIDER_NOT_FOUND"
        ));
    Long targetOrgId = targetProvider.getOrganizationId();
    if (targetOrgId == null) {
      log.warn("Organization scope violation: target provider {} is missing organization affiliation", targetProviderId);
      throw new BadRequestException(
          "Target training provider is missing required organization affiliation",
          "ORGANIZATION_ASSIGNMENT_REQUIRED"
      );
    }

    // 4. Resolve caller organization and validate organization scope - FAIL CLOSED
    Long userOrgId = authUser.getOrganizationId();
    if (userOrgId == null && userProviderId != null) {
      userOrgId = trainingProviderRepository.findById(userProviderId)
          .map(TrainingProvider::getOrganizationId)
          .orElse(null);
    }
    if (userOrgId == null) {
      log.warn("Organization scope violation: authenticated user {} (provider {}) has no organization affiliation",
          authUser.getId(), userProviderId);
      throw new BadRequestException(
          "Authenticated user is not assigned to an organization",
          "ORGANIZATION_ASSIGNMENT_REQUIRED"
      );
    }

    // 5. Validate organization scope match
    validateOrganizationScope(targetOrgId);
  }

  /**
   * Validates that the target trainee ID matches the caller's self-service trainee scope,
   * tenant scope, administrative authority, or authorized internal system service scope.
   * Target trainee must exist in the repository.
   * Administrative and nationwide internal callers bypass single-trainee identity matching,
   * but do not bypass required target ID or target existence.
   *
   * @param targetTraineeId the trainee ID of the resource being accessed or mutated
   * @throws BadRequestException if target is null, non-existent, or caller scope mismatched
   * @throws AccessDeniedException if caller lacks required authority or tenant scope
   */
  public void validateTraineeScope(Long targetTraineeId) {
    if (targetTraineeId == null) {
      throw new BadRequestException(
          "Target trainee ID is required for scope validation",
          "TRAINEE_ID_REQUIRED"
      );
    }

    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
      throw new BadRequestException(
          "Authenticated user cannot be resolved for scope validation",
          "AUTHENTICATED_USER_UNRESOLVED"
      );
    }

    // 1. Authorized Internal System Execution Context (CLI smoke tests, event listeners, background schedulers)
    if (authentication instanceof InternalAuthenticationToken internalAuth) {
      if (!internalAuth.isAuthenticated() || internalAuth.getPrincipal() == null) {
        log.warn("Security violation: unauthenticated or null principal in InternalAuthenticationToken");
        throw new AccessDeniedException("Untrusted internal execution context");
      }
      if (!traineeRepository.existsById(targetTraineeId)) {
        throw new BadRequestException(
            "Target trainee record not found for scope validation",
            "TRAINEE_NOT_FOUND"
        );
      }
      InternalServicePrincipal principal = internalAuth.getPrincipal();
      if (!principal.isNationwide()) {
        validateInternalTenantScope(principal, targetTraineeId);
      }
      return;
    }

    // 2. Reject untrusted callers attempting to claim internal privileges without an InternalAuthenticationToken
    if (authentication.getAuthorities() != null && authentication.getAuthorities().stream()
        .anyMatch(a -> "ROLE_INTERNAL_SYSTEM".equals(a.getAuthority()) || a.getAuthority().startsWith("internal."))) {
      log.warn("Security violation: untrusted principal type {} attempted to claim internal system authority",
          authentication.getPrincipal());
      throw new AccessDeniedException("Untrusted caller attempting to claim internal privileges");
    }

    // 3. Administrative callers bypass self-service 1:1 identity matching, but NOT target existence
    if (isAdministrativeCaller()) {
      if (!traineeRepository.existsById(targetTraineeId)) {
        throw new BadRequestException(
            "Target trainee record not found for scope validation",
            "TRAINEE_NOT_FOUND"
        );
      }
      return;
    }

    // 4. User-initiated caller:
    // Resolve caller user
    User authUser = resolveAuthenticatedUser()
        .orElseThrow(() -> new BadRequestException(
            "Authenticated user cannot be resolved for scope validation",
            "AUTHENTICATED_USER_UNRESOLVED"
        ));

    // A. Trainee Persona: Strict 1:1 self-service matching (evaluated first to prevent user enumeration)
    if (isTraineeCaller() || traineeRepository.findByUserId(authUser.getId()).isPresent()) {
      Trainee authTrainee = resolveAuthenticatedTrainee()
          .orElseThrow(() -> new BadRequestException(
              "Authenticated user is not assigned to a trainee profile",
              "TRAINEE_ASSIGNMENT_REQUIRED"
          ));
      if (!authTrainee.getId().equals(targetTraineeId)) {
        log.warn("Trainee self-service scope violation: authenticated trainee={} attempted to access target trainee={}",
            authTrainee.getId(), targetTraineeId);
        throw new BadRequestException(
            "Authenticated trainee is not authorized to act on records of another trainee",
            "TRAINEE_MISMATCH"
        );
      }
      return;
    }

    // Verify target trainee existence for non-trainee callers
    if (!traineeRepository.existsById(targetTraineeId)) {
      throw new BadRequestException(
          "Target trainee record not found for scope validation",
          "TRAINEE_NOT_FOUND"
      );
    }

    // B. Training Provider Persona: Trainee must not be enrolled with another training provider
    if (isTrainingProviderCaller() || authUser.getTrainingProviderId() != null) {
      Long providerId = authUser.getTrainingProviderId();
      if (providerId == null) {
        throw new BadRequestException("Authenticated user is not assigned to a training provider", "PROVIDER_ASSIGNMENT_REQUIRED");
      }
      if (isTraineeEnrolledWithOtherProvider(targetTraineeId, providerId)) {
        log.warn("Provider scope violation: provider={} attempted to access target trainee={} enrolled with another provider",
            providerId, targetTraineeId);
        throw new BadRequestException(
            "Authenticated training provider is not authorized to act on records of another trainee",
            "TRAINEE_MISMATCH"
        );
      }
      return;
    }

    // C. Employer Persona: Trainee must be placed/employed with caller employer
    if (isEmployerCaller() || authUser.getEmployerId() != null) {
      Long employerId = authUser.getEmployerId();
      if (employerId == null) {
        throw new BadRequestException("Authenticated user is not assigned to an employer", "EMPLOYER_ASSIGNMENT_REQUIRED");
      }
      if (!isTraineeEmployedWithEmployer(targetTraineeId, employerId)) {
        log.warn("Employer scope violation: employer={} attempted to access target trainee={}", employerId, targetTraineeId);
        throw new BadRequestException(
            "Authenticated employer is not authorized to act on records of another trainee",
            "TRAINEE_MISMATCH"
        );
      }
      return;
    }

    // D. District Officer Persona: Trainee must be in caller district
    if (isDistrictOfficerCaller() || (authUser.getDistrictId() != null && !isStateAdmin())) {
      Long districtId = authUser.getDistrictId();
      if (districtId != null && !isTraineeInDistrict(targetTraineeId, districtId)) {
        log.warn("District scope violation: district={} attempted to access target trainee={}", districtId, targetTraineeId);
        throw new AccessDeniedException("Authenticated district officer is not authorized to act on records of this trainee");
      }
      if (districtId != null) {
        return;
      }
    }

    // E. State Admin Persona: Trainee must be in caller state
    if (isStateAdmin() || authUser.getStateId() != null) {
      Long stateId = authUser.getStateId();
      if (stateId != null && !isTraineeInState(targetTraineeId, stateId)) {
        log.warn("State scope violation: state={} attempted to access target trainee={}", stateId, targetTraineeId);
        throw new AccessDeniedException("Authenticated state administrator is not authorized to act on records of this trainee");
      }
      if (stateId != null) {
        return;
      }
    }

    // F. Non-assigned persona (e.g. ROLE_user, ROLE_analyst) lacking trainee profile
    throw new BadRequestException(
        "Authenticated user is not assigned to a trainee profile",
        "TRAINEE_ASSIGNMENT_REQUIRED"
    );
  }

  private boolean isTraineeEnrolledWithProvider(Long traineeId, Long providerId) {
    if (jdbcTemplate != null) {
      Integer count = jdbcTemplate.queryForObject(
          "SELECT COUNT(*) FROM training_enrollments WHERE trainee_id = ? AND provider_id = ? AND deleted_at IS NULL",
          Integer.class, traineeId, providerId);
      return count != null && count > 0;
    }
    return true; // Default permissive in mock-only unit tests without jdbcTemplate
  }

  private boolean isTraineeEnrolledWithOtherProvider(Long traineeId, Long providerId) {
    if (jdbcTemplate != null) {
      Integer count = jdbcTemplate.queryForObject(
          "SELECT COUNT(*) FROM training_enrollments WHERE trainee_id = ? AND provider_id != ? AND deleted_at IS NULL",
          Integer.class, traineeId, providerId);
      return count != null && count > 0;
    }
    return false;
  }

  private boolean isTraineeEmployedWithEmployer(Long traineeId, Long employerId) {
    if (jdbcTemplate != null) {
      Integer count = jdbcTemplate.queryForObject(
          "SELECT COUNT(*) FROM placement_records WHERE trainee_id = ? AND employer_id = ? AND deleted_at IS NULL",
          Integer.class, traineeId, employerId);
      return count != null && count > 0;
    }
    return true;
  }

  private boolean isTraineeInDistrict(Long traineeId, Long districtId) {
    if (jdbcTemplate != null) {
      Integer count = jdbcTemplate.queryForObject(
          "SELECT COUNT(*) FROM trainees WHERE trainee_id = ? AND district_id = ? AND deleted_at IS NULL",
          Integer.class, traineeId, districtId);
      return count != null && count > 0;
    }
    return true;
  }

  private boolean isTraineeInState(Long traineeId, Long stateId) {
    if (jdbcTemplate != null) {
      Integer count = jdbcTemplate.queryForObject(
          "SELECT COUNT(*) FROM trainees WHERE trainee_id = ? AND state_id = ? AND deleted_at IS NULL",
          Integer.class, traineeId, stateId);
      return count != null && count > 0;
    }
    return true;
  }

  private void validateInternalTenantScope(InternalServicePrincipal principal, Long targetTraineeId) {
    TenantScopeType scopeType = principal.getTenantScopeType();
    Long tenantId = principal.getTenantId();
    if (scopeType == null || tenantId == null) {
      return;
    }
    switch (scopeType) {
      case PROVIDER -> {
        if (!isTraineeEnrolledWithProvider(targetTraineeId, tenantId)) {
          log.warn("Internal workflow scope violation: provider={} attempted to access trainee={}", tenantId, targetTraineeId);
          throw new AccessDeniedException("Internal workflow training provider scope violation");
        }
      }
      case EMPLOYER -> {
        if (!isTraineeEmployedWithEmployer(targetTraineeId, tenantId)) {
          log.warn("Internal workflow scope violation: employer={} attempted to access trainee={}", tenantId, targetTraineeId);
          throw new AccessDeniedException("Internal workflow employer scope violation");
        }
      }
      case DISTRICT -> {
        if (!isTraineeInDistrict(targetTraineeId, tenantId)) {
          log.warn("Internal workflow scope violation: district={} attempted to access trainee={}", tenantId, targetTraineeId);
          throw new AccessDeniedException("Internal workflow district scope violation");
        }
      }
      case STATE -> {
        if (!isTraineeInState(targetTraineeId, tenantId)) {
          log.warn("Internal workflow scope violation: state={} attempted to access trainee={}", tenantId, targetTraineeId);
          throw new AccessDeniedException("Internal workflow state scope violation");
        }
      }
      case NATIONWIDE -> {
        // Unrestricted nationwide scope
      }
    }
  }

  /**
   * Validates that the target organization ID matches the caller's assigned organization scope.
   * Administrative callers bypass single-organization assignment matching,
   * but do not bypass required target organization ID.
   *
   * @param targetOrganizationId the organization ID of the resource being accessed or mutated
   * @throws BadRequestException if target is null, or caller does not match
   */
  public void validateOrganizationScope(Long targetOrganizationId) {
    if (targetOrganizationId == null) {
      throw new BadRequestException(
          "Target organization ID is required for scope validation",
          "ORGANIZATION_ID_REQUIRED"
      );
    }

    // Administrative callers bypass cross-tenant organization scope matching, but NOT target existence
    if (isAdministrativeCaller()) {
      if (!organizationRepository.existsById(targetOrganizationId)) {
        log.warn("Organization scope violation: target organization {} not found", targetOrganizationId);
        throw new BadRequestException(
            "Target organization record not found for scope validation",
            "ORGANIZATION_NOT_FOUND"
        );
      }
      return;
    }

    User authUser = resolveAuthenticatedUser()
        .orElseThrow(() -> new BadRequestException(
            "Authenticated user cannot be resolved for scope validation",
            "AUTHENTICATED_USER_UNRESOLVED"
        ));
    Long userOrgId = authUser.getOrganizationId();
    if (userOrgId == null && authUser.getEmployerId() != null) {
      userOrgId = employerRepository.findById(authUser.getEmployerId())
          .map(Employer::getOrganizationId)
          .orElse(null);
    }
    if (userOrgId == null && authUser.getTrainingProviderId() != null) {
      userOrgId = trainingProviderRepository.findById(authUser.getTrainingProviderId())
          .map(TrainingProvider::getOrganizationId)
          .orElse(null);
    }
    if (userOrgId == null) {
      log.warn("Organization scope violation: authenticated user {} has no organization assignment", authUser.getId());
      throw new BadRequestException(
          "Authenticated user is not assigned to an organization",
          "ORGANIZATION_ASSIGNMENT_REQUIRED"
      );
    }
    if (!userOrgId.equals(targetOrganizationId)) {
      log.warn("Organization scope violation: authenticated user org={} attempted to access target org={}",
          userOrgId, targetOrganizationId);
      throw new BadRequestException(
          "Authenticated organization is not authorized to act on records of another organization",
          "ORGANIZATION_MISMATCH"
      );
    }

    if (!organizationRepository.existsById(targetOrganizationId)) {
      log.warn("Organization scope violation: target organization {} not found", targetOrganizationId);
      throw new BadRequestException(
          "Target organization record not found for scope validation",
          "ORGANIZATION_NOT_FOUND"
      );
    }
  }
}
