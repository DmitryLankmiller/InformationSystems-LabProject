package ru.ifmo.se.repository;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import ru.ifmo.se.cache.LogL2Cache;
import ru.ifmo.se.model.Human;

@ApplicationScoped
public class HumanLookupRepository {
    @PersistenceContext(unitName = "city-PU")
    private EntityManager em;

    @LogL2Cache
    public Optional<Human> findById(int id) {
        return Optional.ofNullable(em.find(Human.class, id));
    }
}
