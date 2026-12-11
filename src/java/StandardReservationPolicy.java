import java.time.LocalDate;

final class StandardReservationPolicy implements ReservationPolicy {
    @Override
    public int maxActiveReservations() {
        return 2;
    }

    @Override
    public LocalDate expiryDate(LocalDate reservedOn) {
        return reservedOn.plusDays(7);
    }

    @Override
    public boolean hasExpired(LocalDate expiry, LocalDate today) {
        return today.isAfter(expiry);
    }
}
