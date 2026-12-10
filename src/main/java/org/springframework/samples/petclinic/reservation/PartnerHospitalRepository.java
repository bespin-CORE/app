package org.springframework.samples.petclinic.reservation;

import java.util.List;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PartnerHospitalRepository extends JpaRepository<PartnerHospital, Integer> {

	@Cacheable("hospitals")
	List<PartnerHospital> findAllByOrderByRegionAscNameAsc();

	@Cacheable("hospitalsByRegion")
	List<PartnerHospital> findByRegionOrderByNameAsc(String region);

	@Cacheable("hospitalRegions")
	@Query("select distinct h.region from PartnerHospital h order by h.region")
	List<String> findRegions();

}
