final class StandardRegistrationPolicy implements RegistrationPolicy {
    @Override
    public String rejectionReason(String studentId, String fullName, String phone, boolean agreed) {
        // ---- Field presence checks (none of the 3 may be empty) ----
        if (studentId == null || studentId.trim().isEmpty()) {
            return "Student ID Number is required.";
        }
        if (fullName == null || fullName.trim().isEmpty()) {
            return "Full Name is required.";
        }
        if (phone == null || phone.trim().isEmpty()) {
            return "Phone Number is required.";
        }
        if (!phone.trim().matches("[\\d+()\\-\\s]+")
                || phone.replaceAll("[^\\d]", "").length() < 7) {
            return "Phone Number must contain at least 7 digits and only phone-number characters.";
        }
        if (!agreed) {
            return "You must agree to the Terms and Conditions before registering.";
        }

        // ---- Student ID Number must be exactly 8 digits (no letters, no email) ----
        if (!studentId.trim().matches("\\d{8}")) {
            return "Student ID Number must be exactly 8 digits "
                    + "(numbers only, e.g. 20231234). Letters, spaces, '@' and other "
                    + "characters are not allowed.";
        }

        // ---- Full Name must include both a given name and a surname ----
        String[] nameParts = fullName.trim().split("\\s+");
        if (nameParts.length < 2) {
            return "Full Name must include both a first name and a surname. "
                    + "Please enter your complete name as it appears on your school records.";
        }
        for (String np : nameParts) {
            if (np.replace("-", "").replace("'", "").length() < 2
                    || !np.matches("[A-Za-z][A-Za-z'-]*")) {
                return "Each part of your Full Name must start with a letter "
                        + "and contain only letters, hyphens or apostrophes.";
            }
        }

        return null;
    }
}
