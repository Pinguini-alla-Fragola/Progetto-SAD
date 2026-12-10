/*
 * Codice fiscale dell'operatore nel modulo «Nuovo operatore»: come sul server se ne controlla solo la forma, sedici
 * lettere o cifre, senza verificare il carattere di controllo finale.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { avviaOperatori, erroreCodiceFiscale } from '../../main/resources/static/js/operatori.js';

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

/** Modulo «Nuovo operatore» ridotto a ciò che serve per la tipologia e la casella «a distanza». */
function moduloOperatore() {
    const campo = valore => ({
        value: valore,
        eventi: {},
        addEventListener(tipo, fn) { (this.eventi[tipo] ??= []).push(fn); },
        dispatchEvent(evento) { for (const fn of this.eventi[evento.type] ?? []) fn(evento); }
    });
    const riga = { hidden: false };
    const centroPicus = { disabled: false, checked: false, closest: selettore => (selettore === 'label' ? riga : null) };
    const parti = { 'fieldset.campi-form': { disabled: true }, '.picus-esito': { textContent: '' }, 'button[type="submit"]': {} };
    const form = {
        elements: { tipo: campo('INTERNO_BANCO'), centroPicus, codiceFiscale: campo(''), comune: { append() {} } },
        querySelector: selettore => parti[selettore] ?? null,
        addEventListener() {}
    };
    return { form, riga, centroPicus };
}

test('per un operatore esterno la casella «a distanza» non compare e perde la spunta', async t => {
    const fetchPrecedente = globalThis.fetch;
    t.after(() => { globalThis.fetch = fetchPrecedente; });
    globalThis.fetch = async url => {
        if (url === '/api/catalogo/comuni' || url === '/api/catalogo/misure') return Response.json([]);
        throw new Error('URL imprevisto: ' + url);
    };
    const { form, riga, centroPicus } = moduloOperatore();

    await avviaOperatori(form);
    assert.deepEqual([riga.hidden, centroPicus.disabled], [false, false], 'interno: la casella si usa');

    centroPicus.checked = true;
    form.elements.tipo.value = 'ESTERNO_PAGATO_BANCO';
    form.elements.tipo.dispatchEvent({ type: 'change' });
    assert.deepEqual([riga.hidden, centroPicus.disabled, centroPicus.checked], [true, true, false]);

    form.elements.tipo.value = 'INTERNO_BANCO';
    form.elements.tipo.dispatchEvent({ type: 'change' });
    assert.deepEqual([riga.hidden, centroPicus.disabled, centroPicus.checked], [false, false, false],
        'tornando a interno ricompare senza spunta');
});
