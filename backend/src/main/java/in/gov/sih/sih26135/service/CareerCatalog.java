package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.career.CareerSkills.Option;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class CareerCatalog {
  private final JdbcTemplate jdbc;

  public CareerCatalog(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Option> roles() {
    return readOptions("""
        SELECT r.job_role_id,r.job_role_name,a.alias FROM job_roles r LEFT JOIN career_role_aliases a USING (job_role_id)
        WHERE r.deleted_at IS NULL AND r.lifecycle_status_id=1 ORDER BY r.job_role_name,r.job_role_id,a.alias
        """);
  }

  public List<Option> skills() {
    return readOptions("""
        SELECT s.skill_id,s.skill_name,a.alias FROM skills s LEFT JOIN career_skill_aliases a USING (skill_id)
        WHERE s.deleted_at IS NULL AND s.lifecycle_status_id=1 ORDER BY s.skill_name,s.skill_id,a.alias
        """);
  }

  public static Option resolve(String text, List<Option> options, boolean role) {
    if (text == null || text.isBlank()) return null;
    String lookup = exactKey(text);
    var exactNames = options.stream().filter(option -> exactKey(option.name()).equals(lookup)).limit(2).toList();
    if (role && !exactNames.isEmpty()) return exactNames.size() == 1 ? exactNames.get(0) : null;
    var exactAliases = options.stream().filter(option -> option.aliases().stream().anyMatch(alias -> exactKey(alias).equals(lookup)))
        .limit(2).toList();
    if (!exactAliases.isEmpty()) return exactAliases.size() == 1 ? exactAliases.get(0) : null;
    if (!exactNames.isEmpty()) return exactNames.size() == 1 ? exactNames.get(0) : null;
    return new KeywordSearch(text).resolveWithAliases(options, Option::name, Option::aliases, role);
  }

  private static String exactKey(String name) {
    return Normalizer.normalize(name, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
  }

  SkillIndex skillIndex(List<Option> options) {
    var skills = options.stream().collect(Collectors.toMap(Option::id, option -> option));
    var alternatives = jdbc.query("SELECT skill_id,alternative_skill_id FROM career_skill_alternatives ORDER BY alternative_skill_id", rs -> {
      Map<Long, List<Long>> result = new HashMap<>();
      while (rs.next()) result.computeIfAbsent(rs.getLong(1), id -> new ArrayList<>()).add(rs.getLong(2));
      return result;
    });
    return new SkillIndex(skills, alternatives);
  }

  private List<Option> readOptions(String query) {
    return jdbc.query(query, rs -> {
      Map<Long, Option> options = new LinkedHashMap<>();
      while (rs.next()) {
        long id = rs.getLong(1);
        if (!options.containsKey(id)) options.put(id, new Option(id, rs.getString(2), new ArrayList<>()));
        String alias = rs.getString(3);
        if (alias != null) options.get(id).aliases().add(alias);
      }
      return options.values().stream().map(option -> new Option(option.id(), option.name(), List.copyOf(option.aliases()))).toList();
    });
  }

  static final class SkillIndex {
    private final Map<Long, Option> skills;
    private final Map<Long, List<Long>> alternatives;
    private final Map<String, Option> aliases = new HashMap<>();
    private final Map<Long, List<KeywordSearch>> trainingQueries = new HashMap<>();

    private SkillIndex(Map<Long, Option> skills, Map<Long, List<Long>> alternatives) {
      this.skills = skills;
      this.alternatives = alternatives;
      skills.values().forEach(skill -> skill.aliases().forEach(alias -> aliases.put(exactKey(alias), skill)));
    }

    Option canonical(long skillId) {
      var skill = skills.get(skillId);
      return skill == null ? null : aliases.getOrDefault(exactKey(skill.name()), skill);
    }

    List<Long> members(long skillId) {
      var ids = new ArrayList<Long>();
      ids.add(skillId);
      alternatives.getOrDefault(skillId, List.of()).stream().filter(skills::containsKey).forEach(ids::add);
      return ids.stream().map(id -> {
        var normalized = canonical(id);
        return normalized == null ? id : normalized.id();
      }).distinct().toList();
    }

    boolean covers(long skillId, Set<Long> courseSkills, String subject) {
      var members = members(skillId);
      if (courseSkills.stream().anyMatch(id -> {
        var normalized = canonical(id);
        return members.contains(normalized == null ? id : normalized.id());
      })) return true;
      return trainingQueries.computeIfAbsent(skillId, id -> members(id).stream().map(skills::get)
          .filter(java.util.Objects::nonNull).flatMap(skill -> java.util.stream.Stream.concat(
              java.util.stream.Stream.of(skill.name()), skill.aliases().stream())).distinct().map(KeywordSearch::new).toList())
          .stream().anyMatch(query -> query.matchesSkill(subject));
    }
  }
}
