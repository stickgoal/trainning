package com.demo.saa.agent.tools;

import com.demo.saa.domain.Product;
import com.demo.saa.service.MockDataService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 商品工具。
 */
@Component
public class ProductTools {

    private final MockDataService mockDataService;

    public ProductTools(MockDataService mockDataService) {
        this.mockDataService = mockDataService;
    }

    @Tool(description = "根据关键词搜索商品（可匹配商品名称、品类、描述），返回商品ID、名称、价格、库存概要。")
    public String searchProducts(@ToolParam(description = "搜索关键词，例如：耳机、跑鞋、咖啡") String keyword) {
        List<Product> products = mockDataService.searchProducts(keyword);
        if (products.isEmpty()) {
            return "未找到与「" + keyword + "」相关的商品，可以换个关键词试试";
        }
        return "为您找到 " + products.size() + " 件相关商品：\n" + products.stream()
                .map(p -> String.format("- [%s] %s | 品类：%s | 价格：¥%s | 库存：%d",
                        p.getProductId(), p.getName(), p.getCategory(), p.getPrice(), p.getStock()))
                .collect(Collectors.joining("\n"));
    }

    @Tool(description = "根据商品ID查询商品详情，包括价格、库存、完整描述。")
    public String getProductDetail(@ToolParam(description = "商品ID，例如 P1001") String productId) {
        return mockDataService.findProduct(productId)
                .map(p -> String.format("商品详情：\n- 商品ID：%s\n- 名称：%s\n- 品类：%s\n- 价格：¥%s\n- 库存：%d\n- 描述：%s",
                        p.getProductId(), p.getName(), p.getCategory(), p.getPrice(), p.getStock(), p.getDescription()))
                .orElse("未找到商品 " + productId);
    }

    @Tool(description = "根据品类推荐热销商品（按库存充足度排序，仅推荐有货商品）。")
    public String recommendProducts(@ToolParam(description = "商品品类，例如：数码、服饰、食品、家居、电脑") String category) {
        List<Product> products = mockDataService.recommendByCategory(category);
        if (products.isEmpty()) {
            return "「" + category + "」品类暂无有货商品";
        }
        return "「" + category + "」品类热门推荐：\n" + products.stream()
                .map(p -> String.format("- [%s] %s | ¥%s | %s",
                        p.getProductId(), p.getName(), p.getPrice(), p.getDescription()))
                .collect(Collectors.joining("\n"));
    }
}
