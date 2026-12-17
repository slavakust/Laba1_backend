package app.repository;

import app.model.Car;
import app.model.CarStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CarRepository extends JpaRepository<Car, String> {

    boolean existsByPlateNumberIgnoreCase(String plateNumber);

    @Query("select count(c) > 0 from Car c where c.driver.id = :driverId")
    boolean existsByDriverId(@Param("driverId") String driverId);

    @Query("""
            select c from Car c left join fetch c.driver d left join fetch d.owner
            where type(c) in :carClasses
              and c.status in :statuses
              and c.productionYear >= :minYear
              and (lower(c.model) like :pattern escape '\\' or lower(c.brand) like :pattern escape '\\')
            order by c.id
            """)
    List<Car> findFilteredWithDriver(
            @Param("carClasses") List<Class<? extends Car>> carClasses,
            @Param("statuses") List<CarStatus> statuses,
            @Param("minYear") int minYear,
            @Param("pattern") String pattern
    );

    @Query("select c from Car c left join fetch c.driver d left join fetch d.owner where c.id = :id")
    Optional<Car> findByIdWithDriver(@Param("id") String id);
}
