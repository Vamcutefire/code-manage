package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class JiraIssue {

    private String id;
    private String key;
    private Map<String, Object> fields;

    public String getSummary() {
        if (fields != null && fields.containsKey("summary")) {
            return fields.get("summary").toString();
        }
        return "";
    }

    public String getDescription() {
        if (fields != null && fields.containsKey("description")) {
            return fields.get("description").toString();
        }
        return "";
    }

    public String getStatus() {
        if (fields != null && fields.containsKey("status")) {
            Map<String, Object> status = (Map<String, Object>) fields.get("status");
            if (status != null && status.containsKey("name")) {
                return status.get("name").toString();
            }
        }
        return "";
    }
}