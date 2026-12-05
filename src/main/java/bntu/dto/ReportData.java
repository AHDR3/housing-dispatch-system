package bntu.dto;

public record ReportData(ReportRows rows, Metrics metrics) {

    public record Metrics(long newCount, long activeCount, long overdueCount, long resolvedCount) {
    }
}
