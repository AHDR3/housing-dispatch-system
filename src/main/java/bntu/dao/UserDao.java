package bntu.dao;

import bntu.model.UserAccount;

import java.util.Optional;

public interface UserDao {

    Optional<UserAccount> findByLogin(String login);
}
