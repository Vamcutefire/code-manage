package org.example.smartcustomer.config;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Qdrant 向量数据库配置。
 * 本地启动方式：下载 qdrant 二进制后 ./qdrant，默认 HTTP 6333 / gRPC 6334。
 */
@Configuration
@Getter
public class QdrantConfig {

    @Value("${qdrant.host:localhost}")
    private String host;

    @Value("${qdrant.port:6333}")
    private int httpPort;

    @Value("${qdrant.grpc-port:6334}")
    private int grpcPort;

    @Value("${qdrant.collection-name:code_elements}")
    private String collectionName;

    @Value("${qdrant.question-memory-collection-name:question_understanding_memory}")
    private String questionMemoryCollectionName;

    @Value("${qdrant.vector-size:1536}")
    private int vectorSize;

    @Bean
    public QdrantClient qdrantClient() {
        QdrantGrpcClient grpcClient = QdrantGrpcClient.newBuilder(host, grpcPort, false).build();
        return new QdrantClient(grpcClient);
    }
}
