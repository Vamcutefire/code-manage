package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class BranchPointDetector {

    private static final Pattern REQUEST_OPTION_PATTERN =
        Pattern.compile("if\\s*\\(\\s*request\\.isOn\\(AvOption\\.([A-Za-z0-9_]+)\\)\\s*\\)");
    private static final Pattern REQUEST_BOOLEAN_PATTERN =
        Pattern.compile("if\\s*\\(\\s*request\\.(is[A-Za-z0-9_]+)\\(\\)\\s*\\)");
    private static final Pattern STRING_UTILS_NOT_EMPTY_PATTERN =
        Pattern.compile("if\\s*\\(\\s*StringUtils\\.isNotEmpty\\(\\s*request\\.get([A-Za-z0-9_]+)\\(\\)\\s*\\)\\s*\\)");
    private static final Pattern OBJECTS_EQUALS_PATTERN =
        Pattern.compile("if\\s*\\(\\s*Objects\\.equals\\(\\s*request\\.get([A-Za-z0-9_]+)\\(\\)\\s*,\\s*([A-Za-z0-9_.]+)\\s*\\)\\s*\\)");

    public List<BranchPoint> detect(String methodLabel, String source) {
        List<BranchPoint> points = new ArrayList<>();
        if (source == null || source.isBlank()) {
            return points;
        }

        int index = 1;
        Matcher matcher = REQUEST_OPTION_PATTERN.matcher(source);
        while (matcher.find()) {
            String option = matcher.group(1);
            points.add(point(methodLabel, index++, matcher.group(), "request.options." + option,
                "请确认这次请求 options 是否包含 " + option, option + "=true", option + "=false"));
        }

        matcher = REQUEST_BOOLEAN_PATTERN.matcher(source);
        while (matcher.find()) {
            String method = matcher.group(1);
            if ("isOn".equals(method)) continue;
            String field = decapitalize(method.substring(2));
            points.add(point(methodLabel, index++, matcher.group(), "request." + field,
                "请确认这次请求 " + field + " 是否为 true", field + "=true", field + "=false"));
        }

        matcher = STRING_UTILS_NOT_EMPTY_PATTERN.matcher(source);
        while (matcher.find()) {
            String field = decapitalize(matcher.group(1));
            points.add(point(methodLabel, index++, matcher.group(), "request." + field + ".present",
                "请确认这次请求 " + field + " 是否有值", field + " 有值", field + " 为空"));
        }

        matcher = OBJECTS_EQUALS_PATTERN.matcher(source);
        while (matcher.find()) {
            String field = decapitalize(matcher.group(1));
            String expected = matcher.group(2);
            points.add(point(methodLabel, index++, matcher.group(), "request." + field + ".equals." + expected,
                "请确认这次请求 " + field + " 是否等于 " + expected, field + "=" + expected, field + "!=" + expected));
        }
        return points;
    }

    private BranchPoint point(String methodLabel, int index, String condition, String factKey,
                              String question, String trueLabel, String falseLabel) {
        BranchPoint point = new BranchPoint();
        point.setId("bp-" + index);
        point.setMethodLabel(methodLabel);
        point.setCondition(condition);
        point.setRequiredFactKey(factKey);
        point.setQuestion(question);
        point.setTruePathLabel(trueLabel);
        point.setFalsePathLabel(falseLabel);
        return point;
    }

    private String decapitalize(String value) {
        if (value == null || value.isBlank()) return value;
        return Character.toLowerCase(value.charAt(0)) + value.substring(1);
    }
}
