package it.unina.picus.utenze.interno.applicazione;

import java.util.Locale;
import java.util.Set;

/**
 * Password troppo comuni per essere accettate, anche se rispettano la lunghezza minima: un elenco locale e piccolo,
 * senza servizi esterni, controllato all'attivazione e al recupero ({@link PoliticaPassword}).
 *
 * <p>Fonte: le prime 100 password di almeno 12 caratteri, in minuscolo e senza doppioni, dell'elenco
 * {@code Passwords/Common-Credentials/xato-net-10-million-passwords-100000.txt} di SecLists
 * (https://github.com/danielmiessler/SecLists), ordinato per frequenza. Licenza MIT,
 * Copyright (c) 2018 Daniel Miessler (https://github.com/danielmiessler/SecLists/blob/master/LICENSE).</p>
 */
final class PasswordComuni {

    private static final Set<String> ELENCO = Set.of(
            "123qweasdzxc", "1qaz2wsx3edc", "q1w2e3r4t5y6", "1q2w3e4r5t6y",
            "mailcreated5240", "qazwsxedcrfv", "123456qwerty", "qwerty123456",
            "sojdlg123aljg", "qwertyqwerty", "123456654321", "motherfucker",
            "polniypizdec0211", "leavemealone", "gfhjkmgfhjkm", "qazwsxedc123",
            "ghjcnjgfhjkm", "zxcasdqwe123", "ghhh47hj7649", "sonyericsson",
            "123456789qwe", "1qazxsw23edc", "masterbating", "qwerasdfzxcv",
            "123456789987654321", "123456123456", "112233445566", "websolutions",
            "qweasdzxc123", "chickenwing101", "unbelievable", "flvbybcnhfnjh",
            "123321123321", "ghbdtnrfrltkf", "1qaz2wsx3edc4rfv", "123456789123456789",
            "finalfantasy", "contortionist", "123qwe123qwe", "pornographic",
            "newproject2004", "masturbation", "justinbieber", "businessbabe",
            "administrator", "needforspeed", "123456789123", "masterbaiting",
            "scandinavian", "maurolarastefy", "domainlock2005", "momsanaladventure",
            "hd764nw5d7e1vb1", "123456789012", "supernatural", "qazwsxedcrfvtgb",
            "counterstrike", "professional", "ghjcnjghjcnj", "dkflbvbhjdbx",
            "admin18533362", "vfvfvskfhfve", "fkmnthyfnbdf", "qazxswedcvfr",
            "23176djivanfros", "123456789qwerty", "111111111111", "zaq1xsw2cde3",
            "dkflbvbhjdyf", "123456789abc", "1111111111zz", "whosyourdaddy",
            "qwertyasdfgh", "541233432442", "123456789qaz", "ghbdtnghbdtn",
            "12345678900987654321", "123123123123", "intelligence", "010203040506",
            "vanyarespekt", "fktrcfylhjdbx", "12345678901234567890", "102030405060",
            "fktrcfylhjdyf", "devilmaycry4", "combat123654", "89231243658s",
            "123456789qqq", "transformers", "chesterfield", "123123qweqwe",
            "qwertyytrewq", "qwerty123456789", "q1w2e3r4t5y6u7", "password1234",
            "saun24865709", "123qwe456rty", "1234567890qw", "zqjphsyf6ctifgu");

    private PasswordComuni() {
    }

    /** @return vero se la password, senza distinguere maiuscole e minuscole né spazi ai lati, è nell'elenco */
    static boolean contiene(String password) {
        return password != null && ELENCO.contains(password.strip().toLowerCase(Locale.ROOT));
    }
}