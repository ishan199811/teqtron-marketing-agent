package com.salesswift.marketing.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * Loads packaged Teqtron Agent Skills (cold email, LinkedIn note, LinkedIn post)
 * from src/main/resources/skills/ per Section 4 of the Design Plan.
 */
@Service
public class SkillLoaderService {

    private static final Logger log = LoggerFactory.getLogger(SkillLoaderService.class);
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String loadSkill(String skillName) {
        return cache.computeIfAbsent(skillName, name -> {
            String path = "skills/" + name + ".md";
            ClassPathResource resource = new ClassPathResource(path);
            try (var is = resource.getInputStream()) {
                return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                log.warn("Could not load Teqtron skill file {}: {}", path, ex.getMessage());
                return "";
            }
        });
    }
}
