package com.jaweb.repository;

import com.jaweb.model.Quiz;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface QuizRepository extends MongoRepository<Quiz, String> {

    java.util.Optional<Quiz> findByPinCode(String pinCode);

    java.util.Optional<Quiz> findByTitle(String title);
}
