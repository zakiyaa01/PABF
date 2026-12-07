package com.unand.asrama.repository;

import com.unand.asrama.entity.FasilAlokasi;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FasilAlokasiRepository extends JpaRepository<FasilAlokasi, Integer> {
    List<FasilAlokasi> findByFasilIdOrderByGedungIdAscLorongAsc(Integer fasilId);
    List<FasilAlokasi> findByGedungId(Integer gedungId);
    Optional<FasilAlokasi> findByGedungIdAndLorongIgnoreCase(Integer gedungId, String lorong);
    List<FasilAlokasi> findAllByOrderByGedungIdAscLorongAsc();
}
