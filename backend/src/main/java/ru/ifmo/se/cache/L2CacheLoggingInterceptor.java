package ru.ifmo.se.cache;

import java.util.logging.Logger;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceUnit;

@LogL2Cache
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class L2CacheLoggingInterceptor {
    private static final Logger LOGGER = Logger.getLogger(L2CacheLoggingInterceptor.class.getName());
    private static final boolean ENABLED = Boolean.parseBoolean(System.getenv("L2_CACHE_LOGGING"));

    @PersistenceUnit(unitName = "city-PU")
    private EntityManagerFactory entityManagerFactory;

    @AroundInvoke
    public Object logCacheStatistics(InvocationContext context) throws Exception {
        if (!ENABLED) {
            return context.proceed();
        }

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        if (!statistics.isStatisticsEnabled()) {
            statistics.setStatisticsEnabled(true);
        }

        try {
            return context.proceed();
        } finally {
            LOGGER.info(() -> "L2 cache totals after %s.%s hits=%d misses=%d".formatted(
                context.getMethod().getDeclaringClass().getSimpleName(),
                context.getMethod().getName(),
                statistics.getSecondLevelCacheHitCount(),
                statistics.getSecondLevelCacheMissCount()));
        }
    }
}
