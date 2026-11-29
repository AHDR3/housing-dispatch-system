package bntu.dto;

import bntu.model.RequestStatus;

public record StatusChange(Long version, RequestStatus status) {
}
