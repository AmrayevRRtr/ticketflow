package com.ticketflow.catalog.application;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableCaching
@EnableConfigurationProperties(ShowCacheProperties.class)
class CatalogConfiguration {

    @Bean
    Clock catalogClock() {
        return Clock.systemUTC();
    }

    @Bean
    CacheManager catalogCacheManager(ShowCacheProperties properties) {
        CaffeineCacheManager manager = new CaffeineCacheManager(CatalogService.SHOW_DETAILS_CACHE);
        manager.setAllowNullValues(false);
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(properties.maximumSize())
                .expireAfterWrite(properties.ttl()));
        return new TransactionAwareCacheManagerProxy(manager);
    }
}
