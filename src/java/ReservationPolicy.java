import java.time.LocalDate;

/** Active reservation limit and pickup window. */
public interface ReservationPolicy {
    int maxActiveReservations();
    LocalDate expiryDate(LocalDate reservedOn);
    boolean hasExpired(LocalDate expiry, LocalDate today);
}
