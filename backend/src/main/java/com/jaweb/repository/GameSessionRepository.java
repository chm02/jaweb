package com.jaweb.repository;

import com.jaweb.model.GameSession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface GameSessionRepository extends MongoRepository<GameSession, String> {

    Optional<GameSession> findByPinCode(String pinCode);
}
