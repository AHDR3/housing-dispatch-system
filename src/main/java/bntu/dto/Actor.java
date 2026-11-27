package bntu.dto;

import bntu.model.Role;

public record Actor(long id, String login, String displayName, Role role) {
}
