package app.service;

import app.exception.ValidationException;
import app.model.CarType;
import org.springframework.stereotype.Component;

import java.time.Year;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class DomainValidator {
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern VALID_EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    public static final double MAX_MILEAGE = 10_000_000.0;
    public static final double MAX_DISTANCE = 1_000_000.0;
    public static final long MAX_HOURS = 10_000L;

    public String resolveOrGenerateId(String id) {
        if (id == null || id.isBlank()) {
            return UUID.randomUUID().toString();
        }
        if (id.length() > 64 || !SAFE_ID.matcher(id).matches()) {
            throw new ValidationException("ID must contain only letters, digits, '-' or '_' up to 64 chars");
        }
        return id;
    }

    public String requireLookupId(String id, String entityName) {
        if (id == null || id.isBlank()) {
            throw new ValidationException(entityName + " id is required");
        }
        return id.trim();
    }

    public void validateNewCar(String brand, String model, String plateNumber, Integer year, Double mileage, CarType type) {
        validateCarText(brand, "Brand", 100);
        validateCarText(model, "Model", 100);
        validateCarText(plateNumber, "Plate number", 32);
        if (type == null) throw new ValidationException("Car type must be ECONOMY or PREMIUM");
        if (year == null) throw new ValidationException("Production year is required");
        validateProductionYear(year);
        validateMileage(mileage);
    }

    public void validateCarText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new ValidationException(fieldName + " must be non-blank up to " + maxLength + " chars");
        }
    }

    public void validateProductionYear(int year) {
        int maxYear = Year.now().getValue() + 1;
        if (year < 1990 || year > maxYear) {
            throw new ValidationException("Year must be between 1990 and " + maxYear);
        }
    }

    public void validateMileage(Double mileage) {
        if (mileage == null || !Double.isFinite(mileage) || mileage < 0 || mileage > MAX_MILEAGE) {
            throw new ValidationException("Mileage must be finite between 0 and " + MAX_MILEAGE);
        }
    }

    public void validateDriverName(String name) {
        if (name == null || name.isBlank() || name.trim().length() > 100) {
            throw new ValidationException("Driver name must be non-blank up to 100 chars");
        }
    }

    public String validateAndNormalizeEmail(String email) {
        if (email == null || email.trim().length() > 150 || !VALID_EMAIL.matcher(email.trim()).matches()) {
            throw new ValidationException("Valid email is required");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public void validateAgeAndExperience(Integer age, Integer experience) {
        if (age == null || age < 18 || age > 120) {
            throw new ValidationException("Driver age must be between 18 and 120");
        }
        if (experience == null || experience < 0) {
            throw new ValidationException("Experience cannot be negative");
        }
        if (experience > (age - 16)) {
            throw new ValidationException("Experience cannot exceed age minus 16");
        }
    }

    public void validateReturnMetrics(long hours, double distance, double resultingMileage) {
        if (hours <= 0 || hours > MAX_HOURS) {
            throw new ValidationException("Hours must be between 1 and " + MAX_HOURS);
        }
        if (!Double.isFinite(distance) || distance < 0 || distance > MAX_DISTANCE) {
            throw new ValidationException("Distance must be finite between 0 and " + MAX_DISTANCE);
        }
        if (!Double.isFinite(resultingMileage) || resultingMileage > MAX_MILEAGE) {
            throw new ValidationException("Resulting mileage exceeds maximum limit");
        }
    }

    public String normalizePlate(String plateNumber) {
        return plateNumber.trim().toUpperCase(Locale.ROOT);
    }

    public String toLikePattern(String query) {
        if (query == null || query.isBlank()) {
            return "%";
        }
        String escaped = query.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
