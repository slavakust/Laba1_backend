package app.repository;

import app.model.Rental;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RentalRepository extends JpaRepository<Rental, String> {

    @Query("""
            select r from Rental r join fetch r.car join fetch r.driver
            where r.active in :activeValues
            order by r.startedAt desc, r.id asc
            """)
    List<Rental> findFilteredWithDetails(@Param("activeValues") List<Boolean> activeValues);

    @Query("select r from Rental r join fetch r.car join fetch r.driver where r.id = :id")
    Optional<Rental> findByIdWithDetails(@Param("id") String id);

    Optional<Rental> findFirstByCarIdAndActiveTrue(String carId);

    boolean existsByCarId(String carId);

    boolean existsByDriverId(String driverId);

    boolean existsByDriverIdAndActiveTrue(String driverId);
}
