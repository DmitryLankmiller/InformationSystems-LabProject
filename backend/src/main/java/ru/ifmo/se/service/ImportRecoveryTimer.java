package ru.ifmo.se.service;

import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.ejb.Schedule;
import jakarta.ejb.Singleton;
import jakarta.ejb.TransactionAttribute;
import jakarta.ejb.TransactionAttributeType;
import jakarta.inject.Inject;

@Singleton
@TransactionAttribute(TransactionAttributeType.NOT_SUPPORTED)
public class ImportRecoveryTimer {
    private static final Logger LOGGER = Logger.getLogger(ImportRecoveryTimer.class.getName());

    @Inject
    private ImportCityService importService;

    @Schedule(hour = "*", minute = "*", second = "*/10", persistent = false)
    public void retryPendingCleanups() {
        try {
            importService.retryPendingCleanups();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Не удалось продолжить компенсацию импортов.", e);
        }
    }
}
