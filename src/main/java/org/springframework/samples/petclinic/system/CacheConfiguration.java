/*
 * Copyright 2012-2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.samples.petclinic.system;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * Enables Spring Cache with graceful fallback to database lookups when Valkey/Redis cache
 * operations fail.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
class CacheConfiguration implements CachingConfigurer {

	private static final Logger log = LoggerFactory.getLogger(CacheConfiguration.class);

	@Override
	public CacheErrorHandler errorHandler() {
		return new CacheErrorHandler() {
			@Override
			public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
				logWarn("GET", cache, key, exception);
			}

			@Override
			public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
				logWarn("PUT", cache, key, exception);
			}

			@Override
			public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
				logWarn("EVICT", cache, key, exception);
			}

			@Override
			public void handleCacheClearError(RuntimeException exception, Cache cache) {
				String cacheName = (cache != null) ? cache.getName() : "unknown";
				log.warn("Cache CLEAR failed for cache='{}'; ignoring (cause={}: {})", cacheName,
						exception.getClass().getSimpleName(), exception.getMessage());
				log.debug("Cache CLEAR failure detail for cache='{}'", cacheName, exception);
			}

			private void logWarn(String operation, Cache cache, Object key, RuntimeException exception) {
				String cacheName = (cache != null) ? cache.getName() : "unknown";
				String action = "GET".equals(operation) ? "falling back to DB" : "ignoring";
				log.warn("Cache {} failed for cache='{}', key='{}'; {} (cause={}: {})", operation, cacheName, key,
						action, exception.getClass().getSimpleName(), exception.getMessage());
				log.debug("Cache {} failure detail for cache='{}', key='{}'", operation, cacheName, key, exception);
			}
		};
	}

}
