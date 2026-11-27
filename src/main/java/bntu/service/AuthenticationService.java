package bntu.service;

import bntu.dto.Actor;

public interface AuthenticationService {

    Login login(String login, String password);

    Actor requireActor(String token);

    void logout(String token);

    record Login(String token, Actor actor) {
    }
}
