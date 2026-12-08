import { api } from './area-client.js';
import { leggiAOgniApertura } from './apertura-impostazioni.js';
import { formattaDataOra } from './formato-data.js';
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
const CONFLITTO = 'Un altro account del Banco ha cambiato questa regola nel frattempo: ora vedi quella in vigore. '
    + 'Se serve, ripeti la scelta.';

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
        ? { testo: `Scadute il ${scadenza}`, tono: 'attesa' }
        : { testo: `Aperte fino al ${scadenza}`, tono: 'ok' };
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

/** Collega la riga e il modulo di una regola; restituisce la sua lettura. */
function collegaRegola({ suffisso, endpoint, esito: idEsito }) {
    const id = nome => byId(`${nome}-${suffisso}`);
    const leva = id('leva-correzioni');
    const stato = id('stato-correzioni');
    const riprova = id('riprova-regole-correzioni');
    const modulo = id('scadenza-correzioni');
    const esito = byId(idEsito);
    if (!leva || !stato || !riprova || !modulo || !esito) return async () => undefined;
    const campo = modulo.elements.scadenza;
    const salva = modulo.querySelector('button[type="submit"]');
    // La regola letta, con la revisione che il server confronta a ogni salvataggio.
    let regola = null;
    let inCorso = false;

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
        esito.textContent = messaggio;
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

    const leggi = async () => {
        if (inCorso) return;
        occupa(true);
        esito.textContent = '';
        riprova.hidden = true;
        try {
            mostra(await api(endpoint));
        } catch (errore) {
            nonLetta(errore.message);
        } finally {
            occupa(false);
            leva.disabled = !regola;
        }
    };

    /** Salva la regola; con un 409 rilegge quella in vigore e lo dice. */
    const salvaRegola = async corpo => {
        occupa(true);
        esito.textContent = '';
        try {
            mostra(await api(endpoint, {
                method: 'PUT',
                body: { ...corpo, versioneRecord: regola.versioneRecord }
            }));
            return true;
        } catch (errore) {
            if (errore.stato !== 409) {
                esito.textContent = errore.message;
                return false;
            }
            try {
                campo.value = giornoDiRoma(regola.scadenzaCorrezioni);
                mostra(await api(endpoint));
                esito.textContent = CONFLITTO;
            } catch (lettura) {
                nonLetta('La regola è cambiata nel frattempo e non si è potuta rileggere. ' + lettura.message);
            }
            return false;
        } finally {
            occupa(false);
            leva.disabled = !regola;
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
            esito.textContent = scelta.errore;
            campo.focus();
            return;
        }
        segnaCampo(false);
        if (await salvaRegola({ correzioniAbilitate: true, scadenzaCorrezioni: scelta.scadenza })) {
            esito.textContent = `Salvato: ${descriviRettifiche(regola).testo.toLowerCase()}.`;
        }
    });
    return leggi;
}

/**
 * Collega la scheda Rettifiche delle impostazioni del Banco: una riga a interruttore per regola e, per le regole
 * aperte, la scadenza.
 */
export async function initImpostazioniMonitoraggioBanco() {
    const rettifiche = byId('impostazioni-rettifiche');
    if (!rettifiche) return;
    const letture = REGOLE.map(collegaRegola);
    await leggiAOgniApertura(rettifiche, () => Promise.all(letture.map(leggi => leggi())));
}
