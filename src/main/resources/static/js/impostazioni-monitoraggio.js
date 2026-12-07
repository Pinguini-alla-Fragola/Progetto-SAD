import { api, CODICE_IMPOSTAZIONI_BLOCCATE } from './area-client.js';
import { formattaDataOra } from './formato-data.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';
import { collegaCategorie } from './impostazioni-categorie.js';
import { EVENTI, ascolta } from './eventi-area.js';

const byId = id => document.getElementById(id);

/**
 * Le due finestre di rettifica del Banco: stessi controlli, endpoint e testi propri. Gli identificativi del riquadro
 * finiscono con il suffisso; l'esito dei conteggi OPT conserva l'identificativo storico.
 */
const FINESTRE = [
    { suffisso: 'opt', endpoint: '/api/monitoraggio/configurazione-opt', esito: 'config-correzioni-esito',
        chiuse: 'Rettifiche dei conteggi OPT disattivate: i conteggi inviati non si possono correggere.',
        oggetto: 'Conteggi OPT correggibili' },
    { suffisso: 'schede', endpoint: '/api/monitoraggio/configurazione-schede', esito: 'config-correzioni-schede-esito',
        chiuse: 'Rettifiche delle schede disattivate: le schede inviate non si possono correggere.',
        oggetto: 'Schede degli operatori rettificabili' }
];

/** Stato delle rettifiche come titolo breve, frase di spiegazione e tono del riquadro. */
function descriviRettifiche({ correzioniAbilitate, scadenzaCorrezioni }, finestra) {
    if (!correzioniAbilitate) {
        return { stato: 'chiuse', titolo: 'Rettifiche chiuse', testo: finestra.chiuse };
    }
    if (!scadenzaCorrezioni) {
        return { stato: 'aperte', titolo: 'Rettifiche aperte', testo: finestra.oggetto + ' senza scadenza.' };
    }
    const scadenza = formattaDataOra(scadenzaCorrezioni);
    return Date.parse(scadenzaCorrezioni) <= Date.now()
        ? { stato: 'scadute', titolo: 'Finestra di rettifica scaduta',
            testo: 'Finestra di rettifica scaduta il ' + scadenza + ' (ora di Roma).' }
        : { stato: 'aperte', titolo: 'Rettifiche aperte fino al ' + scadenza,
            testo: finestra.oggetto + ' fino al ' + scadenza + ' (ora di Roma).' };
}

/** Collega il riquadro e il form di una finestra; restituisce la lettura da fare quando il pannello si vede. */
function collegaRettifiche(finestra) {
    const id = nome => byId(`${nome}-${finestra.suffisso}`);
    const form = id('config-correzioni');
    const esito = byId(finestra.esito);
    const stato = id('stato-correzioni');
    const titolo = id('titolo-correzioni');
    const riquadro = id('riquadro-correzioni');
    const modifica = id('modifica-regole-correzioni');
    const riprova = id('riprova-regole-correzioni');
    const annulla = id('annulla-regole-correzioni');
    const ricarica = id('ricarica-regole-correzioni');
    if (!form || !esito || !stato || !modifica || !riprova || !annulla || !ricarica) return () => undefined;
    const salva = form.querySelector('button[type="submit"]');
    const campi = form.querySelector('fieldset');
    const { endpoint } = finestra;
    let regole = null;
    // Revisione delle regole da cui partono i valori del form: cambia solo quando valori e revisione si leggono insieme.
    let revisioneForm = null;
    // Dopo un 409 il form non si salva finché l'utente non ricarica le regole.
    let conflitto = false;
    let inCorso = false;
    let caricamentoTentato = false;
    // La scadenza salvata e come la mostra il campo. L'ora che si ripete quando torna l'ora solare non distingue le due
    // occorrenze: se il campo resta così, si reinvia l'istante salvato.
    let scadenzaSalvata = { istante: null, campo: '' };

    const mostraRegole = aggiornate => {
        regole = aggiornate;
        const descrizione = descriviRettifiche(regole, finestra);
        stato.textContent = descrizione.testo;
        if (titolo) titolo.textContent = descrizione.titolo;
        if (riquadro) riquadro.dataset.stato = descrizione.stato;
        modifica.disabled = false;
    };
    // La scadenza conta solo se le rettifiche sono consentite.
    const aggiornaScadenza = () => {
        form.elements.scadenzaCorrezioni.disabled = !form.elements.correzioniAbilitate.checked;
    };
    form.elements.correzioniAbilitate.addEventListener?.('change', aggiornaScadenza);
    const riempiForm = () => {
        form.elements.correzioniAbilitate.checked = regole.correzioniAbilitate;
        scadenzaSalvata = { istante: regole.scadenzaCorrezioni, campo: daIsoAOraDiRoma(regole.scadenzaCorrezioni) };
        form.elements.scadenzaCorrezioni.value = scadenzaSalvata.campo;
        revisioneForm = regole.versioneRecord;
        aggiornaScadenza();
    };
    const segnalaConflitto = attivo => {
        conflitto = attivo;
        ricarica.hidden = !attivo;
        salva.disabled = attivo;
    };

    const carica = async () => {
        if (inCorso) return;
        inCorso = true;
        caricamentoTentato = true;
        stato.textContent = 'Caricamento delle regole…';
        esito.textContent = '';
        riprova.hidden = true;
        try {
            mostraRegole(await api(endpoint));
        } catch (errore) {
            stato.textContent = '';
            esito.textContent = errore.message;
            riprova.hidden = false;
            // Con le impostazioni richiuse la lettura riparte da sola al prossimo sblocco.
            if (errore?.codice === CODICE_IMPOSTAZIONI_BLOCCATE) caricamentoTentato = false;
        } finally {
            inCorso = false;
        }
    };

    const chiudi = () => {
        form.hidden = true;
        modifica.setAttribute('aria-expanded', 'false');
        modifica.focus();
    };
    modifica.addEventListener('click', () => {
        if (inCorso || !regole) return;
        if (!form.hidden) {
            chiudi();
            return;
        }
        // Durante un conflitto il form riapre le scelte rimaste in sospeso, con il loro avviso.
        if (!conflitto) {
            esito.textContent = '';
            riempiForm();
        }
        form.hidden = false;
        modifica.setAttribute('aria-expanded', 'true');
        form.elements.correzioniAbilitate.focus();
    });
    riprova.addEventListener('click', carica);
    annulla.addEventListener('click', () => {
        if (!inCorso) chiudi();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (inCorso || form.hidden || conflitto) return;
        inCorso = true;
        campi.disabled = salva.disabled = annulla.disabled = true;
        esito.textContent = '';
        try {
            const scadenza = form.elements.correzioniAbilitate.checked ? form.elements.scadenzaCorrezioni.value : '';
            const invariata = Boolean(scadenza) && scadenza === scadenzaSalvata.campo && Boolean(scadenzaSalvata.istante);
            mostraRegole(await api(endpoint, {
                method: 'PUT',
                body: {
                    correzioniAbilitate: form.elements.correzioniAbilitate.checked,
                    // In ora di Roma, come dice il campo: la converte il server. Se non è cambiata, l'istante salvato.
                    scadenzaCorrezioni: (invariata ? scadenzaSalvata.istante : scadenza) || null,
                    // La revisione da cui partono i valori: il server rifiuta con 409 regole nel frattempo cambiate.
                    versioneRecord: revisioneForm
                }
            }));
            chiudi();
            esito.textContent = 'Regole aggiornate.';
        } catch (errore) {
            if (errore.stato === 409) {
                segnalaConflitto(true);
                esito.textContent = 'Le regole sono cambiate dopo che le hai aperte e le tue scelte non sono state '
                    + 'salvate. Ricarica le regole per vedere quelle in vigore, poi ripeti le modifiche.';
            } else {
                esito.textContent = errore.message;
            }
        } finally {
            campi.disabled = annulla.disabled = inCorso = false;
            salva.disabled = conflitto;
            aggiornaScadenza();
        }
    });
    // Valori e revisione si sostituiscono insieme: un salvataggio non può riportare scelte lette su regole superate.
    ricarica.addEventListener('click', async () => {
        if (inCorso || !conflitto) return;
        inCorso = true;
        ricarica.disabled = annulla.disabled = true;
        esito.textContent = 'Caricamento delle regole…';
        try {
            mostraRegole(await api(endpoint));
            riempiForm();
            segnalaConflitto(false);
            esito.textContent = 'Regole ricaricate: controlla i valori e salva di nuovo.';
            form.elements.correzioniAbilitate.focus();
        } catch (errore) {
            esito.textContent = errore.message;
        } finally {
            ricarica.disabled = annulla.disabled = inCorso = false;
        }
    });

    return () => { if (!caricamentoTentato) return carica(); };
}

/**
 * Collega i pannelli Categorie e Rettifiche delle Impostazioni Banco: ciascuno si carica la prima volta che si vede.
 * Rettifiche ha due finestre indipendenti, per i conteggi OPT e per le schede degli operatori (#415).
 */
export async function initImpostazioniMonitoraggioBanco() {
    const impostazioni = byId('impostazioni');
    const categorie = byId('impostazioni-categorie');
    const rettifiche = byId('impostazioni-rettifiche');
    if (!impostazioni || !categorie || !rettifiche) return;
    // Con la protezione attiva le impostazioni si leggono solo dopo lo sblocco.
    const contenuto = categorie.closest('[data-impostazioni-contenuto]');

    const caricaCategorie = collegaCategorie();
    const letture = FINESTRE.map(collegaRettifiche);
    const caricaRettifiche = () => Promise.all(letture.map(leggi => leggi()));
    const caricaPannelloVisibile = () => {
        if (impostazioni.hidden || contenuto?.hidden) return;
        if (!categorie.hidden) return caricaCategorie();
        if (!rettifiche.hidden) return caricaRettifiche();
    };
    for (const evento of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA, EVENTI.IMPOSTAZIONI_SBLOCCATE]) {
        ascolta(evento, caricaPannelloVisibile);
    }
    await caricaPannelloVisibile();
}
