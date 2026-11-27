package bntu.model;

import bntu.dto.Actor;

public record UserAccount(Actor actor, byte[] salt, byte[] passwordHash) {
}
