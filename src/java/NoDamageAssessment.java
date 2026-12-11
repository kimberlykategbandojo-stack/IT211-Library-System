final class NoDamageAssessment implements DamageAssessment {
    @Override
    public int charge() {
        return 0;
    }
}
