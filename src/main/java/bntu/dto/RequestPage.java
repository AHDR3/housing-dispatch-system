package bntu.dto;

import bntu.model.DispatchRequest;

import java.util.List;

public record RequestPage(List<DispatchRequest> items, long total, int page, int pageSize) {
}
