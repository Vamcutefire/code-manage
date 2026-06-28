package org.example.smartcustomer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "local-code")
public class LocalCodeConfig {

    private String basePath;
    private String indexFile = "code-index.json";
    private List<String> fileExtensions = List.of("java", "xml", "yml", "properties", "json");
    private boolean autoRefresh = true;
    private int refreshInterval = 3600;

    public String getBasePath() { return basePath; }
    public void setBasePath(String basePath) { this.basePath = basePath; }

    public String getIndexFile() { return indexFile; }
    public void setIndexFile(String indexFile) { this.indexFile = indexFile; }

    public List<String> getFileExtensions() { return fileExtensions; }
    public void setFileExtensions(List<String> fileExtensions) { this.fileExtensions = fileExtensions; }

    public boolean isAutoRefresh() { return autoRefresh; }
    public void setAutoRefresh(boolean autoRefresh) { this.autoRefresh = autoRefresh; }

    public int getRefreshInterval() { return refreshInterval; }
    public void setRefreshInterval(int refreshInterval) { this.refreshInterval = refreshInterval; }
}