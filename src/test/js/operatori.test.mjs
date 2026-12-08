/*
 * Codice fiscale dell'operatore nel modulo «Nuovo operatore»: come sul server se ne controlla solo la forma, sedici
 * lettere o cifre, senza verificare il carattere di controllo finale.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { erroreCodiceFiscale } from '../../main/resources/static/js/operatori.js';

test('sedici lettere o cifre bastano, anche in minuscolo, con spazi o con un carattere di controllo sbagliato', () => {
    for (const valore of ['RSSMRA85T10A562S', 'rssmra85t10a562s', 'RSS MRA 85T10 A562S', 'RSSMRA85T10A562X', '1234567890123456']) {
        assert.equal(erroreCodiceFiscale(valore), null, valore);
    }
});

test('vuoto, con simboli o con un numero diverso di caratteri: il testo dice cosa correggere', () => {
    assert.equal(erroreCodiceFiscale('   '), 'Inserisci il codice fiscale');
    assert.equal(erroreCodiceFiscale(undefined), 'Inserisci il codice fiscale');
    assert.equal(erroreCodiceFiscale('RSSMRA85T10-562S'), 'Usa solo lettere e numeri');
    assert.equal(erroreCodiceFiscale('RSSMRA85T10A562'), 'Servono 16 caratteri tra lettere e numeri: ne hai scritti 15');
    assert.equal(erroreCodiceFiscale('80012345676'), 'Servono 16 caratteri tra lettere e numeri: ne hai scritti 11');
});
