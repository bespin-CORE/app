package org.springframework.samples.petclinic.system;

/**
 * Extra work {@link StartupWarmup} repeats before the pod accepts traffic, for code that
 * an anonymous page view does not reach. Steps must not change data.
 */
public interface WarmupStep {

	void warm();

}
