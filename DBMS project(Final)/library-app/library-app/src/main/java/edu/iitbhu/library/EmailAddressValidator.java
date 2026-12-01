package edu.iitbhu.library;

import java.util.regex.Pattern;

final class EmailAddressValidator {

    private static final Pattern EMAIL_PATTERN =
        Pattern.compile("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");

    private EmailAddressValidator() {}

    static boolean isValid(String email) {
        return email != null && email.length() <= 150 && EMAIL_PATTERN.matcher(email).matches();
    }
}
