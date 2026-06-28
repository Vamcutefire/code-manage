package com.codex.codeindex;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgeGraphSemanticsTest {
    @Test
    void extractsSqlTableAccessByOperationType() {
        List<KnowledgeGraphSemantics.TableAccess> accesses = KnowledgeGraphSemantics.extractTableAccesses("""
                select * from order_item oi join sku s on oi.sku_id = s.id;
                update user_profile set last_login = now() where id = ?;
                insert into audit_log(id, message) values (?, ?);
                delete from temp_order where expire_time < now();
                """);

        assertTrue(accesses.contains(new KnowledgeGraphSemantics.TableAccess("order_item", "READS_TABLE")));
        assertTrue(accesses.contains(new KnowledgeGraphSemantics.TableAccess("sku", "READS_TABLE")));
        assertTrue(accesses.contains(new KnowledgeGraphSemantics.TableAccess("user_profile", "WRITES_TABLE")));
        assertTrue(accesses.contains(new KnowledgeGraphSemantics.TableAccess("audit_log", "WRITES_TABLE")));
        assertTrue(accesses.contains(new KnowledgeGraphSemantics.TableAccess("temp_order", "WRITES_TABLE")));
    }

    @Test
    void detectsNameIntentConflictWhenGetterWritesData() {
        KnowledgeGraphSemantics.OperationProfile profile = KnowledgeGraphSemantics.profileOperation(
                "getUserInfo",
                List.of(new KnowledgeGraphSemantics.TableAccess("user_info", "WRITES_TABLE"))
        );

        assertEquals("READ", profile.nameIntent());
        assertEquals("WRITE", profile.actualIntent());
        assertTrue(profile.conflict());
    }

    @Test
    void buildsStableSemanticDocumentFromGraphFacts() {
        KnowledgeGraphSemantics.SemanticInput input = new KnowledgeGraphSemantics.SemanticInput(
                "endpoint",
                "com.example.OrderController#queryOrder(java.lang.Long)",
                "OrderController",
                "queryOrder",
                "GET /api/order/detail",
                "查询订单详情",
                List.of("java.lang.Long"),
                "com.example.OrderDetailDTO",
                List.of("orderService.queryOrder", "orderMapper.selectById"),
                List.of("order", "order_item"),
                List.of(),
                List.of("order.query.timeout"),
                List.of("read-operation", "endpoint", "order")
        );

        String document = KnowledgeGraphSemantics.semanticDocument(input);

        assertTrue(document.contains("类型: endpoint"));
        assertTrue(document.contains("接口: GET /api/order/detail"));
        assertTrue(document.contains("注释: 查询订单详情"));
        assertTrue(document.contains("读取表: order, order_item"));
        assertTrue(document.contains("配置: order.query.timeout"));
        assertTrue(document.contains("语义标签: read-operation, endpoint, order"));
        assertFalse(document.contains("null"));
    }
}
