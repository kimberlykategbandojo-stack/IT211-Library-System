import java.time.LocalDate;
import java.util.function.BooleanSupplier;

/** Reservation limit, queue promotion and pickup window. */
public interface ReservationPolicy {
    int maxActiveReservations();

    /** Keep blocked readers in line and skip eligibility checks until a copy is free. */
    default boolean canPromote(int freeCopies, BooleanSupplier eligible) {
        return freeCopies > 0 && eligible.getAsBoolean();
    }

    LocalDate expiryDate(LocalDate reservedOn);
    boolean hasExpired(LocalDate expiry, LocalDate today);
}
