import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { mostraFatto } from './attesa-pulsante.js';
import { mostraEsito } from './esiti-form.js';
import { leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { alGiorno, formattaDataOra, ilGiorno } from './formato-data.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';

const byId = id => document.getElementById(id);

/**
 * Le due regole di rettifica del Banco, per le schede delle OPT e per quelle degli operatori (#415): stessi controlli,
 * endpoint propri. Gli identificativi della riga e del modulo finiscono con il suffisso; l'esito delle schede delle
 * OPT conserva l'identificativo storico.
 */
const REGOLE = [
    { suffisso: 'opt', endpoint: '/api/monitoraggio/configurazione-opt', esito: 'config-correzioni-esito' },
    { suffisso: 'schede', endpoint: '/api/monitoraggio/configurazione-schede', esito: 'config-correzioni-schede-esito' }
];

/** Una scadenza scelta con il calendario vale fino alla fine di quel giorno, in ora di Roma. */
const FINE_DEL_GIORNO = 'T23:59:59';
const FORMATO_GIORNO = new Intl.DateTimeFormat('it-IT', {
    day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Europe/Rome'
});
const CONFLITTO = 'Un altro account ha appena cambiato questa regola: ora vedi quella aggiornata. Se serve, ripeti la scelta.';

/** Il giorno di Roma di un istante, come lo scrive un campo data; vuoto se l'istante manca. */
export function giornoDiRoma(iso) {
    return daIsoAOraDiRoma(iso).slice(0, 10);
}

/** «15 gen 2027» se la scadenza chiude a fine giornata, come quelle scelte con il calendario; altrimenti anche l'ora. */
export function descriviScadenza(iso) {
    const locale = daIsoAOraDiRoma(iso);
    if (!locale) return '';
    return locale.endsWith('T23:59') ? FORMATO_GIORNO.format(new Date(iso)) : formattaDataOra(iso);
}

/**
 * Stato di una regola, come riga breve con il tono del pallino.
 *
 * @param {{correzioniAbilitate: boolean, scadenzaCorrezioni: string | null}} regola regola letta dal server
 * @param {number} [adesso] istante di riferimento, in millisecondi
 * @returns {{testo: string, tono: string}} tono vuoto, «ok» o «attesa»
 */
export function descriviRettifiche({ correzioniAbilitate, scadenzaCorrezioni }, adesso = Date.now()) {
    if (!correzioniAbilitate) return { testo: 'Chiuse', tono: '' };
    if (!scadenzaCorrezioni) return { testo: 'Aperte, senza scadenza', tono: 'ok' };
    const scadenza = descriviScadenza(scadenzaCorrezioni);
    return Date.parse(scadenzaCorrezioni) <= adesso
        ? { testo: `Scadute ${ilGiorno(scadenza)}`, tono: 'attesa' }
        : { testo: `Aperte fino ${alGiorno(scadenza)}`, tono: 'ok' };
}

/**
 * Scadenza da inviare per il giorno scelto: nessuna se il campo è vuoto, quella salvata se il giorno non è cambiato
 * (anche se non chiudeva a fine giornata), altrimenti la fine del giorno scelto in ora di Roma, che il server converte.
 *
 * @returns {{scadenza: string | null} | {errore: string}}
 */
export function scadenzaDaInviare(giorno, salvata, oggi) {
    if (!giorno) return { scadenza: null };
    if (salvata && giorno === giornoDiRoma(salvata)) return { scadenza: salvata };
    if (giorno < oggi) return { errore: 'Scegli oggi o un giorno successivo.' };
    return { scadenza: giorno + FINE_DEL_GIORNO };
}

const oggiARoma = () => giornoDiRoma(new Date().toISOString());

/** Collega la riga e il modulo di una regola; restituisce la sua lettura e la sua rilettura in silenzio. */
function collegaRegola({ suffisso, endpoint, esito: idEsito }) {
    const id = nome => byId(`${nome}-${suffisso}`);
    const leva = id('leva-correzioni');
    const stato = id('stato-correzioni');
    const riprova = id('riprova-regole-correzioni');
    const modulo = id('scadenza-correzioni');
    const esito = byId(idEsito);
    if (!leva || !stato || !riprova || !modulo || !esito) return { leggi: async () => undefined, rileggi: async () => undefined };
    const campo = modulo.elements.scadenza;
    const salva = modulo.querySelector('button[type="submit"]');
    // La regola letta, con la revisione che il server confronta a ogni salvataggio.
    let regola = null;
    let inCorso = false;
    // Ogni lettura apre un turno e valgono solo i risultati del turno in corso: una lettura o un salvataggio partiti in
    // un'apertura precedente non mostrano uno stato superato e non toccano gli interruttori di quella nuova.
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };

    const aiuto = campo.getAttribute('aria-describedby');
    // Un giorno errato è descritto anche dall'esito, così il lettore di schermo dice l'errore sul campo.
    const segnaCampo = errore => {
        if (errore) {
            campo.setAttribute('aria-invalid', 'true');
            campo.setAttribute('aria-describedby', `${aiuto} ${esito.id}`);
        } else {
            campo.removeAttribute('aria-invalid');
            campo.setAttribute('aria-describedby', aiuto);
        }
    };
    const mostra = letta => {
        // Un giorno scritto e non ancora salvato resta nel campo anche quando la regola si rilegge.
        const scritto = regola && campo.value !== giornoDiRoma(regola.scadenzaCorrezioni) ? campo.value : null;
        regola = letta;
        const { testo, tono } = descriviRettifiche(letta);
        stato.textContent = testo;
        if (tono) stato.dataset.tono = tono;
        else delete stato.dataset.tono;
        leva.setAttribute('aria-checked', String(letta.correzioniAbilitate));
        leva.disabled = false;
        leva.hidden = false;
        riprova.hidden = true;
        modulo.hidden = !letta.correzioniAbilitate;
        campo.min = oggiARoma();
        campo.value = scritto ?? giornoDiRoma(letta.scadenzaCorrezioni);
    };
    const nonLetta = messaggio => {
        regola = null;
        stato.textContent = '';
        mostraEsito(esito, messaggio, { errore: true });
        leva.hidden = true;
        modulo.hidden = true;
        riprova.hidden = false;
    };
    const occupa = attivo => {
        inCorso = attivo;
        leva.disabled = salva.disabled = attivo;
        if (attivo) leva.setAttribute('aria-busy', 'true');
        else leva.removeAttribute('aria-busy');
    };

    const libera = () => {
        occupa(false);
        leva.disabled = !regola;
    };

    /** Legge la regola in vigore, anche con un'altra lettura in corso: quella vecchia non conta più. */
    const leggi = async () => {
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        mostraEsito(esito, '');
        riprova.hidden = true;
        try {
            const letta = await api(endpoint, { condividi: false, sblocco: true });
            if (attuale()) mostra(letta);
        } catch (errore) {
            if (attuale()) nonLetta(errore.message);
        } finally {
            if (attuale()) libera();
        }
    };

    /** Dopo un 409 mostra la regola in vigore e lo dice, se nel frattempo non è cominciata un'altra lettura. */
    const rileggiDopoConflitto = async attuale => {
        try {
            campo.value = giornoDiRoma(regola.scadenzaCorrezioni);
            const letta = await api(endpoint, { condividi: false, sblocco: true });
            if (!attuale()) return;
            mostra(letta);
            mostraEsito(esito, CONFLITTO, { errore: true });
        } catch (lettura) {
            if (attuale()) nonLetta('La regola è cambiata e non si è potuta rileggere. ' + lettura.message);
        }
    };

    /** Salva la regola; vale true solo se il salvataggio riesce e appartiene ancora alla lettura in corso. */
    const salvaRegola = async corpo => {
        const attuale = turnoAttuale();
        occupa(true);
        mostraEsito(esito, '');
        try {
            const salvata = await api(endpoint, {
                method: 'PUT',
                sblocco: true,
                body: { ...corpo, versioneRecord: regola.versioneRecord }
            });
            if (!attuale()) return false;
            mostra(salvata);
            return true;
        } catch (errore) {
            if (!attuale()) return false;
            if (errore.stato === 409) await rileggiDopoConflitto(attuale);
            else mostraEsito(esito, errore.message, { errore: true });
            return false;
        } finally {
            if (attuale()) libera();
        }
    };

    // Aprire o chiudere toglie la scadenza: la si sceglie dopo, nel modulo che compare sotto.
    leva.addEventListener('click', () => {
        if (inCorso || !regola) return;
        segnaCampo(false);
        void salvaRegola({ correzioniAbilitate: !regola.correzioniAbilitate, scadenzaCorrezioni: null });
    });
    riprova.addEventListener('click', () => void leggi());
    campo.addEventListener('input', () => segnaCampo(false));
    modulo.addEventListener('submit', async event => {
        event.preventDefault();
        if (inCorso || !regola) return;
        const scelta = scadenzaDaInviare(campo.value, regola.scadenzaCorrezioni, oggiARoma());
        if ('errore' in scelta) {
            segnaCampo(true);
            mostraEsito(esito, scelta.errore, { errore: true });
            campo.focus();
            return;
        }
        segnaCampo(false);
        if (await salvaRegola({ correzioniAbilitate: true, scadenzaCorrezioni: scelta.scadenza })) {
            // La riga sopra dice già la regola in vigore: basta la spunta sul pulsante.
            mostraFatto(salva, 'Salvato');
        }
    });
    // Rilettura dopo un cambio di un altro account del Banco: non interrompe un salvataggio e tiene il giorno scritto.
    const rileggi = async ({ automatica } = {}) => {
        if (inCorso || !regola) return;
        const attuale = turnoAttuale();
        try {
            const letta = await api(endpoint, { condividi: false, sblocco: true, automatica });
            if (attuale() && !inCorso) mostra(letta);
        } catch {
            // Resta la regola di prima: la prossima apertura la rilegge.
        }
    };
    return { leggi, rileggi };
}

/**
 * Collega la scheda Rettifiche delle impostazioni del Banco: una riga a interruttore per regola e, per le regole
 * aperte, la scadenza.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export async function initImpostazioniMonitoraggioBanco({ segui = iscrivi } = {}) {
    const rettifiche = byId('impostazioni-rettifiche');
    if (!rettifiche) return;
    const regole = REGOLE.map(collegaRegola);
    seguiImpostazioni(rettifiche, occasione => Promise.all(regole.map(({ rileggi }) => rileggi(occasione))), segui);
    await leggiAOgniApertura(rettifiche, () => Promise.all(regole.map(({ leggi }) => leggi())));
}
