package com.agentstudio.finxscope.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import org.springframework.stereotype.Component;

/**
 * User-Agent-Skill three-level permission control.
 *
 * <ul>
 *   <li>NONE: no restriction (foundation switch only).</li>
 *   <li>FILTER: disallowed skills are dropped from prompt/skill routing; explicit
 *       requests fall back to the agent without the skill (with a warning).</li>
 *   <li>REJECT: explicit requests for a disallowed skill are rejected.</li>
 * </ul>
 */
@Component
public class PermissionService {

    public static final String MODE_NONE = "NONE";
    public static final String MODE_FILTER = "FILTER";
    public static final String MODE_REJECT = "REJECT";

    private final FinXScopeProperties properties;

    public PermissionService(FinXScopeProperties properties) {
        this.properties = properties;
    }

    public String mode() {
        if (!properties.getSecurity().isEnabled()) {
            return MODE_NONE;
        }
        String mode = properties.getSecurity().getMode();
        if (mode == null || mode.isBlank()) {
            return MODE_FILTER;
        }
        String normalized = mode.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case MODE_NONE, MODE_FILTER, MODE_REJECT -> normalized;
            default -> MODE_FILTER;
        };
    }

    public boolean isRejectMode() {
        return MODE_REJECT.equals(mode());
    }

    public PermissionDecision check(String userId, String agentName, String skillName) {
        String mode = mode();
        if (MODE_NONE.equals(mode) || skillName == null || skillName.isBlank()) {
            return PermissionDecision.allow(mode);
        }
        FinXScopeProperties.Security security = properties.getSecurity();
        if (security.getDeniedSkills().contains(skillName)) {
            return PermissionDecision.deny(mode, "skill '" + skillName + "' is in the deny list");
        }
        List<String> userDenied = security.getUserDeniedSkills().get(userId);
        if (userDenied != null && userDenied.contains(skillName)) {
            return PermissionDecision.deny(mode, "skill '" + skillName + "' is denied for user '" + userId + "'");
        }
        List<String> allowed = security.getAllowedSkills();
        if (allowed != null && !allowed.isEmpty() && !allowed.contains(skillName)) {
            return PermissionDecision.deny(mode, "skill '" + skillName + "' is not in the allow list");
        }
        return PermissionDecision.allow(mode);
    }

    public boolean isSkillAllowed(String userId, String agentName, String skillName) {
        return check(userId, agentName, skillName).allowed();
    }

    public List<String> allowedSkillNames(String userId, String agentName, Collection<String> allSkillNames) {
        List<String> result = new ArrayList<>();
        for (String name : allSkillNames) {
            if (isSkillAllowed(userId, agentName, name)) {
                result.add(name);
            }
        }
        return result;
    }
}
