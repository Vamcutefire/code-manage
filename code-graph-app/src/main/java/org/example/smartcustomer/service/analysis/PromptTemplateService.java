package org.example.smartcustomer.service.analysis;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@Service
public class PromptTemplateService {

    public String render(String name, String part, Map<String, Object> vars) {
        String template = readTemplate(name, part);
        String rendered = template;
        for (Map.Entry<String, Object> entry : vars.entrySet()) {
            rendered = rendered.replace("{{" + entry.getKey() + "}}",
                entry.getValue() == null ? "" : String.valueOf(entry.getValue()));
        }
        return rendered;
    }

    private String readTemplate(String name, String part) {
        try {
            ClassPathResource resource = new ClassPathResource("prompts/" + name + "." + part + ".st");
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
