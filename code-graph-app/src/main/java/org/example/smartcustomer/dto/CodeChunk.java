package org.example.smartcustomer.dto;

import lombok.Data;

/**
 * 代码知识库中的一个 chunk（通常对应一个方法）。
 * 该对象既会被向量化存入 Qdrant，也携带用于过滤/回显的元数据。
 */
@Data
public class CodeChunk {
    /** 唯一 id，用作 Qdrant point id */
    private String id;
    /** 类全限定名，例如 com.travelsky.espeed.Address */
    private String className;
    /** 方法名 */
    private String methodName;
    /** 方法签名 */
    private String signature;
    /** 文件相对路径 */
    private String filePath;
    /** 起始行 */
    private int startLine;
    /** 结束行 */
    private int endLine;
    /** 被调用的方法列表（逗号分隔） */
    private String calls;
    /** 注解（逗号分隔） */
    private String annotations;
    /** 用于向量化的文本 */
    private String chunkText;
    /** 原始 sourceSnippet */
    private String sourceSnippet;
    /** 检索时的相似度分数 */
    private float score;
}
