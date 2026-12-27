package app.repository;

import app.model.Rental;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RentalRepository extends JpaRepository<Rental, String> {

    @Query("""
            select r from Rental r join fetch r.car join fetch r.driver d left join fetch d.owner o
            where r.active in :activeValues
              and (:allOwners = true or o.id = :ownerId)
            order by r.startedAt desc, r.id asc
            """)
    List<Rental> findFilteredWithDetails(
            @Param("activeValues") List<Boolean> activeValues,
            @Param("allOwners") boolean allOwners,
            @Param("ownerId") String ownerId
    );

    @Query("select r from Rental r join fetch r.car join fetch r.driver d left join fetch d.owner where r.id = :id")
    Optional<Rental> findByIdWithDetails(@Param("id") String id);

    @Query("select r from Rental r join fetch r.car join fetch r.driver d left join fetch d.owner where r.car.id = :carId and r.active = true")
    Optional<Rental> findFirstByCarIdAndActiveTrue(@Param("carId") String carId);

    boolean existsByCarId(String carId);

    boolean existsByDriverId(String driverId);

    boolean existsByDriverIdAndActiveTrue(String driverId);
}
