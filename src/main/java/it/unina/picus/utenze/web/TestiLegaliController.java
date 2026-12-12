package it.unina.picus.utenze.web;

import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import it.unina.picus.utenze.interno.dominio.TestoLegale;

/**
 * Termini e informativa che OPT e operatori leggono prima di attivare l'account e ritrovano dal profilo (#262). Le
 * pagine si aprono anche senza sessione: chi attiva l'account non ha ancora la password. Il nome arriva
 * dall'indirizzo e sceglie solo fra i testi di {@link TestoLegale}; un nome sconosciuto risponde 404.
 */
@Controller
class TestiLegaliController {

    private static final DateTimeFormatter DATA_ESTESA = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN);

    @GetMapping("/legale/{nome}")
    String testo(@PathVariable String nome, Model modello) {
        TestoLegale testo = Arrays.stream(TestoLegale.values())
                .filter(candidato -> candidato.nome().equals(nome))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        modello.addAttribute("titolo", testo.titolo());
        modello.addAttribute("versione", testo.versione());
        modello.addAttribute("diProva", testo.diProva());
        modello.addAttribute("data", testo.data());
        modello.addAttribute("dataEstesa", DATA_ESTESA.format(testo.data()));
        modello.addAttribute("termini", TestoLegale.TERMINI.indirizzo());
        modello.addAttribute("informativa", TestoLegale.INFORMATIVA.indirizzo());
        return "legale/" + testo.nome();
    }
}
