package app.repository;

import app.model.Driver;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DriverRepository extends JpaRepository<Driver, String> {

    boolean existsByEmailIgnoreCase(String email);

    @Query("""
            select distinct d from Driver d
            left join fetch d.owner o
            left join fetch d.rentals r
            left join fetch r.car
            where d.age >= :minAge
              and d.hasDeposit in :depositValues
              and (:requireHasCar = false or exists (select 1 from Car c where c.driver = d))
              and (:requireNoCar = false or not exists (select 1 from Car c where c.driver = d))
              and (:allOwners = true or o.id = :ownerId)
            order by d.id
            """)
    List<Driver> findFilteredWithDetails(
            @Param("minAge") int minAge,
            @Param("depositValues") List<Boolean> depositValues,
            @Param("requireHasCar") boolean requireHasCar,
            @Param("requireNoCar") boolean requireNoCar,
            @Param("allOwners") boolean allOwners,
            @Param("ownerId") String ownerId
    );

    @Query("select distinct d from Driver d left join fetch d.owner left join fetch d.rentals r left join fetch r.car where d.id = :id")
    Optional<Driver> findByIdWithDetails(@Param("id") String id);

    @Query("select d from Driver d left join fetch d.owner where d.id = :id")
    Optional<Driver> findByIdWithOwner(@Param("id") String id);
}
