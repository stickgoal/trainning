package com.demo.saa.service;

import com.demo.saa.domain.LogisticsTrace;
import com.demo.saa.domain.Order;
import com.demo.saa.domain.OrderItem;
import com.demo.saa.domain.OrderStatus;
import com.demo.saa.domain.Product;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模拟业务数据仓储：订单 / 商品 / 物流。
 *
 * <p>真实项目中这里会调用订单中心、商品中心、物流中心的 RPC / REST 接口，
 * 本 Demo 用内存数据代替，保证开箱即用（无需数据库）。
 */
@Service
public class MockDataService {

    private final Map<String, Order> orders = new ConcurrentHashMap<>();
    private final Map<String, Product> products = new ConcurrentHashMap<>();
    private final Map<String, LogisticsTrace> logistics = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        initProducts();
        initOrders();
        initLogistics();
    }

    private void initProducts() {
        products.put("P1001", product("P1001", "降噪蓝牙耳机 Pro", "数码", new BigDecimal("799.00"), 120,
                "主动降噪，40小时续航，支持空间音频"));
        products.put("P1002", product("P1002", "智能手表 Watch 5", "数码", new BigDecimal("1299.00"), 56,
                "血氧心率监测，14天续航，50米防水"));
        products.put("P1003", product("P1003", "轻薄笔记本电脑 Air 14", "电脑", new BigDecimal("5499.00"), 23,
                "14英寸 2.8K 屏，16G+512G，重量1.19kg"));
        products.put("P2001", product("P2001", "纯棉短袖T恤（男）", "服饰", new BigDecimal("99.00"), 300,
                "260g重磅纯棉，多色可选"));
        products.put("P2002", product("P2002", "运动跑鞋 轻风2代", "服饰", new BigDecimal("459.00"), 88,
                "回弹中底，透气网面，适合日常慢跑"));
        products.put("P3001", product("P3001", "咖啡豆 意式拼配 1kg", "食品", new BigDecimal("128.00"), 200,
                "中深烘焙，巧克力与坚果风味"));
        products.put("P3002", product("P3002", "每日坚果礼盒 30袋", "食品", new BigDecimal("169.00"), 150,
                "6种坚果+3种果干，独立小包装"));
        products.put("P4001", product("P4001", "人体工学椅", "家居", new BigDecimal("1899.00"), 12,
                "4D扶手，动态腰托，网布透气"));
    }

    private Product product(String id, String name, String category, BigDecimal price, int stock, String desc) {
        Product p = new Product();
        p.setProductId(id);
        p.setName(name);
        p.setCategory(category);
        p.setPrice(price);
        p.setStock(stock);
        p.setDescription(desc);
        return p;
    }

    private void initOrders() {
        LocalDateTime now = LocalDateTime.now();

        // 订单1：已发货（可演示物流跟踪）
        Order o1 = order("SO20261015001", "U1001", OrderStatus.SHIPPED, now.minusDays(5),
                now.minusDays(5).minusHours(2), now.minusDays(4).minusHours(3), null,
                "SF7894561230789", "北京市朝阳区望京街道某某大厦 18 层");
        o1.setItems(List.of(
                new OrderItem("P1001", "降噪蓝牙耳机 Pro", 1, new BigDecimal("799.00")),
                new OrderItem("P3001", "咖啡豆 意式拼配 1kg", 2, new BigDecimal("128.00"))));
        o1.setTotalAmount(sum(o1.getItems()));
        orders.put(o1.getOrderNo(), o1);

        // 订单2：已签收（可演示7天无理由售后判断）
        Order o2 = order("SO20261015002", "U1001", OrderStatus.DELIVERED, now.minusDays(20),
                now.minusDays(20).minusHours(1), now.minusDays(19), now.minusDays(16),
                "YT556677889012", "北京市朝阳区望京街道某某大厦 18 层");
        o2.setItems(List.of(new OrderItem("P1003", "轻薄笔记本电脑 Air 14", 1, new BigDecimal("5499.00"))));
        o2.setTotalAmount(sum(o2.getItems()));
        orders.put(o2.getOrderNo(), o2);

        // 订单3：待发货（已付款）
        Order o3 = order("SO20261015003", "U1002", OrderStatus.PAID, now.minusDays(1),
                now.minusDays(1).plusMinutes(30), null, null, null,
                "上海市浦东新区张江高科技园区博云路 2 号");
        o3.setItems(List.of(new OrderItem("P2002", "运动跑鞋 轻风2代", 1, new BigDecimal("459.00"))));
        o3.setTotalAmount(sum(o3.getItems()));
        orders.put(o3.getOrderNo(), o3);

        // 订单4：待付款
        Order o4 = order("SO20261015004", "U1002", OrderStatus.PENDING_PAYMENT, now.minusHours(2),
                null, null, null, null, "上海市浦东新区张江高科技园区博云路 2 号");
        o4.setItems(List.of(new OrderItem("P2001", "纯棉短袖T恤（男）", 3, new BigDecimal("99.00"))));
        o4.setTotalAmount(sum(o4.getItems()));
        orders.put(o4.getOrderNo(), o4);
    }

    /**
     * 按商品条目汇总订单金额。
     */
    private BigDecimal sum(List<OrderItem> items) {
        return items.stream()
                .map(OrderItem::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Order order(String orderNo, String userId, OrderStatus status, LocalDateTime createTime,
                        LocalDateTime payTime, LocalDateTime shipTime, LocalDateTime deliverTime,
                        String logisticsNo, String address) {
        Order o = new Order();
        o.setOrderNo(orderNo);
        o.setUserId(userId);
        o.setStatus(status);
        o.setCreateTime(createTime);
        o.setPayTime(payTime);
        o.setShipTime(shipTime);
        o.setDeliverTime(deliverTime);
        o.setLogisticsNo(logisticsNo);
        o.setAddress(address);
        return o;
    }

    private void initLogistics() {
        LocalDateTime now = LocalDateTime.now();

        logistics.put("SO20261015001", trace("SO20261015001", "SF7894561230789", "顺丰速运", List.of(
                node(now.minusDays(4).minusHours(3), "北京朝阳集散中心", "包裹已到达【北京朝阳集散中心】"),
                node(now.minusDays(4).minusHours(1), "北京朝阳集散中心", "包裹已从【北京朝阳集散中心】发出，下一站【北京朝阳望京营业点】"),
                node(now.minusDays(3).minusHours(20), "北京朝阳望京营业点", "包裹已到达【北京朝阳望京营业点】，正在派送中"),
                node(now.minusDays(3).minusHours(18), "北京朝阳望京营业点", "快件已签收，签收人：本人"))));

        logistics.put("SO20261015002", trace("SO20261015002", "YT556677889012", "圆通速递", List.of(
                node(now.minusDays(19), "上海浦东集散中心", "包裹已到达【上海浦东集散中心】"),
                node(now.minusDays(18).minusHours(6), "上海浦东张江营业点", "包裹已到达【上海浦东张江营业点】，正在派送中"),
                node(now.minusDays(16), "上海浦东张江营业点", "快件已签收，签收人：前台"))));
    }

    private LogisticsTrace trace(String orderNo, String logisticsNo, String company, List<LogisticsTrace.TraceNode> traces) {
        LogisticsTrace t = new LogisticsTrace();
        t.setOrderNo(orderNo);
        t.setLogisticsNo(logisticsNo);
        t.setCompany(company);
        t.setTraces(traces);
        return t;
    }

    private LogisticsTrace.TraceNode node(LocalDateTime time, String location, String description) {
        return new LogisticsTrace.TraceNode(time, location, description);
    }

    /**
     * 按订单号查询订单。
     */
    public Optional<Order> findOrder(String orderNo) {
        return Optional.ofNullable(orders.get(normalizeOrderNo(orderNo)));
    }

    /**
     * 查询用户全部订单（按创建时间倒序）。
     */
    public List<Order> findOrdersByUser(String userId) {
        List<Order> result = new ArrayList<>();
        orders.values().stream()
                .filter(o -> o.getUserId().equals(userId))
                .sorted(Comparator.comparing(Order::getCreateTime).reversed())
                .forEach(result::add);
        return result;
    }

    /**
     * 查询订单物流轨迹。
     */
    public Optional<LogisticsTrace> findLogistics(String orderNo) {
        return Optional.ofNullable(logistics.get(normalizeOrderNo(orderNo)));
    }

    /**
     * 按关键词搜索商品（匹配名称、品类、描述）。
     */
    public List<Product> searchProducts(String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        List<Product> result = new ArrayList<>();
        if (kw.isEmpty()) {
            result.addAll(products.values());
        } else {
            products.values().stream()
                    .filter(p -> p.getName().contains(kw)
                            || p.getCategory().contains(kw)
                            || p.getDescription().contains(kw))
                    .forEach(result::add);
        }
        result.sort(Comparator.comparing(Product::getProductId));
        return result;
    }

    /**
     * 查询商品详情。
     */
    public Optional<Product> findProduct(String productId) {
        return Optional.ofNullable(products.get(productId));
    }

    /**
     * 查询某品类下有库存的热销商品。
     */
    public List<Product> recommendByCategory(String category) {
        return products.values().stream()
                .filter(p -> p.getCategory().contains(category) && p.getStock() > 0)
                .sorted(Comparator.comparingInt(Product::getStock).reversed())
                .limit(3)
                .toList();
    }

    /**
     * 归一化订单号：兼容用户输入 "so2026..." 大小写、多余空格等。
     */
    private String normalizeOrderNo(String orderNo) {
        return orderNo == null ? "" : orderNo.trim().toUpperCase();
    }
}
