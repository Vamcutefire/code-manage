package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class JiraComment {

    private String body;

    public JiraComment(String body) {
        this.body = body;
    }
}