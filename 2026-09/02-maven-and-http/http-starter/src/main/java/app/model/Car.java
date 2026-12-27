package app.model;

import app.exception.ValidationException;
import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Entity
@Table(name = "cars")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "car_type", discriminatorType = DiscriminatorType.STRING, length = 31)
public abstract class Car implements Persistable<String> {
    @Id
    @Column(length = 64)
    private String id;

    @Transient
    private boolean entityNew = true;

    @Column(nullable = false, length = 100)
    private String brand;

    @Column(nullable = false, length = 100)
    private String model;

    @Column(name = "plate_number", nullable = false, unique = true, length = 32)
    private String plateNumber;

    @Column(name = "production_year", nullable = false)
    private int productionYear;

    @Column(nullable = false)
    private double mileage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CarStatus status;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_id", unique = true)
    private Driver driver;

    @Version
    private Long version;

    protected Car() {
        this.status = CarStatus.AVAILABLE;
    }

    public Car(String id, String brand, String model, String plateNumber, int productionYear, double mileage) {
        this.id = id;
        this.brand = brand;
        this.model = model;
        this.plateNumber = plateNumber;
        this.productionYear = productionYear;
        this.mileage = mileage;
        this.status = CarStatus.AVAILABLE;
        this.driver = null;
    }

    @Override
    public String getId() { return id; }

    @Override
    public boolean isNew() { return entityNew; }

    @PostLoad
    @PostPersist
    void markNotNew() { this.entityNew = false; }

    public void setId(String id) { this.id = id; }
    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getPlateNumber() { return plateNumber; }
    public void setPlateNumber(String plateNumber) { this.plateNumber = plateNumber; }
    public int getProductionYear() { return productionYear; }
    public void setProductionYear(int productionYear) { this.productionYear = productionYear; }
    public double getMileage() { return mileage; }
    public void setMileage(double mileage) { this.mileage = mileage; }
    public CarStatus getStatus() { return status; }
    public void setStatus(CarStatus status) { this.status = status; }
    public Driver getDriver() { return driver; }
    public void setDriver(Driver driver) { this.driver = driver; }
    public String getDriverId() { return driver != null ? driver.getId() : null; }

    public abstract CarType getType();
    public abstract int getMinAge();
    public abstract int getMinExperience();
    public abstract boolean isDepositRequired();
    public abstract double getHourlyRate();
    public abstract double getFreeKmPerHour();
    public abstract double getExtraKmRate();

    public void validateDriver(Driver driver) {
        if (driver == null) {
            throw new ValidationException("Driver is required");
        }
        if (driver.getAge() < getMinAge()) {
            throw new ValidationException("Driver age " + driver.getAge() + " is below minimum " + getMinAge() + " for " + getType());
        }
        if (driver.getExperience() < getMinExperience()) {
            throw new ValidationException("Driver experience " + driver.getExperience() + " is below minimum " + getMinExperience() + " for " + getType());
        }
        if (isDepositRequired() && !driver.isHasDeposit()) {
            throw new ValidationException("Deposit is required for car type " + getType());
        }
    }

    public double calculateCost(long hours, double distance) {
        if (!Double.isFinite(distance) || distance < 0) {
            throw new ValidationException("Distance must be a finite non-negative number");
        }
        long effectiveHours = Math.max(1L, hours);
        BigDecimal h = BigDecimal.valueOf(effectiveHours);
        BigDecimal base = h.multiply(BigDecimal.valueOf(getHourlyRate()));
        BigDecimal freeKm = h.multiply(BigDecimal.valueOf(getFreeKmPerHour()));
        BigDecimal extraKm = BigDecimal.valueOf(distance).subtract(freeKm).max(BigDecimal.ZERO);
        BigDecimal extraCost = extraKm.multiply(BigDecimal.valueOf(getExtraKmRate()));
        return base.add(extraCost).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
