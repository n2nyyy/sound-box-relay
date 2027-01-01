package ph.soundbox.relay;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

record Payment(long centavos, String phone) {
    private static final Pattern RECEIVED = Pattern.compile(
            "^\\s*You have received\\s+(?:PHP\\s*|₱\\s*)" +
            "([0-9]{1,5}|[0-9]{1,2},[0-9]{3})(?:\\.([0-9]{2}))?" +
            "\\s+of\\s+GCash(?:\\s+from\\s+(.+?)|[.!]?)\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern PHONE = Pattern.compile(
            "(?<![+0-9])(?:0|\\+?63)[ -]*(9(?:[ -]*[0-9]){9})(?![ -]*[0-9])");

    static Payment parse(CharSequence body) {
        if (body == null || body.length() > 1000) return null;
        Matcher incoming = RECEIVED.matcher(body.toString().replace('\u00a0', ' '));
        if (!incoming.matches()) return null;
        long pesos = Long.parseLong(incoming.group(1).replace(",", ""));
        long centavos = pesos * 100 + (incoming.group(2) == null ? 0 : Long.parseLong(incoming.group(2)));
        if (centavos == 0) return null;

        String sender = incoming.group(3);
        // The reference layout places the mobile number after the sender name and before any metadata.
        if (sender == null) return new Payment(centavos, null);
        sender = sender.split("(?i)\\b(?:ref(?:erence)?\\b|balance\\b|transaction\\s+(?:id|no)\\b)", 2)[0];
        Matcher mobile = PHONE.matcher(sender);
        String phone = mobile.find() ? "0" + mobile.group(1).replaceAll("[ -]", "") : null;
        return new Payment(centavos, phone);
    }
}
