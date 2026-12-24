package com.agentstudio.finxscope.memory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Builds and updates a structured user profile from conversation turns.
 */
@Component
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);

    private static final Pattern RISK_LEVEL = Pattern.compile("(保守型|稳健型|平衡型|成长型|激进型|保守|稳健|平衡|激进)");
    private static final Pattern AMOUNT = Pattern.compile(
            "(?:预算|资金|资产|可投资|本金)[^0-9]{0,6}(\\d+(?:\\.\\d+)?\\s*(?:万元|万|亿元|亿|元))");
    private static final Pattern FOCUS_WITH_SUFFIX = Pattern.compile(
            "(?:关注|看好|研究|跟踪)([\\u4e00-\\u9fffA-Za-z0-9]{2,12}?)(?:板块|行业|领域|方向|赛道|股票|基金|产品)");
    private static final Pattern FOCUS_SECTOR = Pattern.compile(
            "(?:关注|看好|研究|跟踪)(科技|消费|医药|新能源|金融|半导体|人工智能|红利|债券|黄金|军工|地产|汽车)");
    private static final Pattern PREFERENCE = Pattern.compile(
            "(?:偏好|喜欢|倾向于?|希望)([^，。；,.;\\n]{2,20})");
    private static final Pattern NAME = Pattern.compile(
            "(?:我叫|我是)([\\u4e00-\\u9fffA-Za-z]{1,8})(?:[，。,.\\s]|$)");

    private final FinXScopeProperties properties;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, UserProfile> profiles = new ConcurrentHashMap<>();

    public UserProfileService(FinXScopeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void load() {
        if (!properties.getMemory().isPersist()) {
            return;
        }
        Path file = storeFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            List<UserProfile> loaded = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<>() {
                    });
            for (UserProfile profile : loaded) {
                if (profile != null && profile.getUserId() != null && !profile.getUserId().isBlank()) {
                    profiles.put(profile.getUserId(), profile);
                }
            }
            log.info("Loaded {} user profile(s)", profiles.size());
        }
        catch (Exception e) {
            log.warn("Cannot load user profiles from {}: {}", file, e.getMessage());
        }
    }

    public UserProfile profile(String userId) {
        String safeUser = userId == null || userId.isBlank() ? "demo-user" : userId;
        return profiles.computeIfAbsent(safeUser, key -> {
            UserProfile profile = new UserProfile();
            profile.setUserId(key);
            String now = Instant.now().toString();
            profile.setCreatedAt(now);
            profile.setUpdatedAt(now);
            return profile;
        });
    }

    public synchronized boolean updateFromText(String userId, String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        UserProfile profile = profile(userId);
        boolean changed = false;

        Matcher risk = RISK_LEVEL.matcher(text);
        if (risk.find()) {
            String level = risk.group(1);
            if (!level.endsWith("型")) {
                level = level + "型";
            }
            changed |= put(profile.getDynamicAttributes(), "riskLevel", level);
            changed |= add(profile.getTags(), "风险偏好:" + level, 8);
        }

        Matcher amount = AMOUNT.matcher(text);
        if (amount.find()) {
            changed |= put(profile.getStaticAttributes(), "investmentAmount", amount.group(1).replaceAll("\\s+", ""));
        }

        Matcher focus = FOCUS_WITH_SUFFIX.matcher(text);
        while (focus.find()) {
            changed |= add(profile.getTags(), "关注:" + focus.group(1).trim(), 8);
        }
        Matcher sector = FOCUS_SECTOR.matcher(text);
        while (sector.find()) {
            changed |= add(profile.getTags(), "关注:" + sector.group(1), 8);
        }

        Matcher preference = PREFERENCE.matcher(text);
        while (preference.find()) {
            String value = preference.group(1).trim();
            if (!value.isEmpty()) {
                changed |= add(profile.getPreferences(), value, 8);
            }
        }

        Matcher name = NAME.matcher(text);
        if (name.find()) {
            String value = name.group(1).trim();
            if (!value.endsWith("型") && !value.contains("投资") && !value.contains("一个")
                    && !value.equals("用户") && !value.equals("保守") && !value.equals("稳健")) {
                changed |= put(profile.getStaticAttributes(), "称呼", value);
            }
        }

        if (changed) {
            profile.setUpdatedAt(Instant.now().toString());
            persist();
        }
        return changed;
    }

    public List<UserProfile> all() {
        return new ArrayList<>(profiles.values());
    }

    public int count() {
        return profiles.size();
    }

    public String summary(String userId) {
        UserProfile profile = profile(userId);
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> entry : profile.getStaticAttributes().entrySet()) {
            parts.add(label(entry.getKey()) + "=" + entry.getValue());
        }
        for (Map.Entry<String, String> entry : profile.getDynamicAttributes().entrySet()) {
            parts.add(label(entry.getKey()) + "=" + entry.getValue());
        }
        if (!profile.getPreferences().isEmpty()) {
            parts.add("偏好=" + String.join("、", profile.getPreferences()));
        }
        if (!profile.getTags().isEmpty()) {
            parts.add("标签=" + String.join("、", profile.getTags()));
        }
        return String.join("；", parts);
    }

    private static String label(String key) {
        return switch (key) {
            case "riskLevel" -> "风险等级";
            case "investmentAmount" -> "可投资金额";
            default -> key;
        };
    }

    private void persist() {
        if (!properties.getMemory().isPersist()) {
            return;
        }
        try {
            Path file = storeFile();
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), new ArrayList<>(profiles.values()));
        }
        catch (IOException e) {
            log.warn("Cannot persist user profiles: {}", e.getMessage());
        }
    }

    private Path storeFile() {
        return Path.of(properties.getDataDir()).toAbsolutePath().normalize().resolve("profiles.json");
    }

    private static boolean put(Map<String, String> map, String key, String value) {
        return !value.equals(map.put(key, value));
    }

    private static boolean add(List<String> list, String value, int max) {
        if (value == null || value.isBlank() || list.contains(value)) {
            return false;
        }
        if (list.size() >= max) {
            list.remove(0);
        }
        list.add(value);
        return true;
    }
}
