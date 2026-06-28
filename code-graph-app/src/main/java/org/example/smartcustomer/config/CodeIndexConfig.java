package org.example.smartcustomer.config;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * IDEA 导出的代码索引 JSON 文件路径配置。
 */
@Configuration
@ConfigurationProperties(prefix = "code-index")
@Getter
public class CodeIndexConfig {
    /** code_index.json 路径 (PSI 代码结构) */
    private String codeIndexPath;
    /** knowledge_graph.json 路径 (节点边关系) */
    private String knowledgeGraphPath;
    /** system_index.json 路径 (端点/表/配置) */
    private String systemIndexPath;
    /** semantic_documents.json 路径 (语义文档，用于向量检索) */
    private String semanticDocumentsPath;
    /** intent_dict.json 路径 (意图词典) */
    private String intentDictPath;
    /** 单个 chunk 最大字符数 */
    private int maxChunkSize = 800;

    public void setCodeIndexPath(String codeIndexPath) { this.codeIndexPath = codeIndexPath; }
    public void setKnowledgeGraphPath(String knowledgeGraphPath) { this.knowledgeGraphPath = knowledgeGraphPath; }
    public void setSystemIndexPath(String systemIndexPath) { this.systemIndexPath = systemIndexPath; }
    public void setSemanticDocumentsPath(String semanticDocumentsPath) { this.semanticDocumentsPath = semanticDocumentsPath; }
    public void setIntentDictPath(String intentDictPath) { this.intentDictPath = intentDictPath; }
    public void setMaxChunkSize(int maxChunkSize) { this.maxChunkSize = maxChunkSize; }
}
