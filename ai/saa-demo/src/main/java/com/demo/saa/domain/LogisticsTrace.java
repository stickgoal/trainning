package com.demo.saa.domain;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 物流轨迹（模拟数据）。
 */
public class LogisticsTrace {

    private String orderNo;
    private String logisticsNo;
    private String company;
    private List<TraceNode> traces;

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public String getLogisticsNo() {
        return logisticsNo;
    }

    public void setLogisticsNo(String logisticsNo) {
        this.logisticsNo = logisticsNo;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public List<TraceNode> getTraces() {
        return traces;
    }

    public void setTraces(List<TraceNode> traces) {
        this.traces = traces;
    }

    /**
     * 单个物流节点。
     */
    public record TraceNode(LocalDateTime time, String location, String description) {
    }
}
