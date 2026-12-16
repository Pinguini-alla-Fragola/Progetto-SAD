import { api } from './area-client.js';
import { conAttesa } from './attesa-pulsante.js';
import { messaggioErrore, mostraErroreSuControllo, mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { caricaComuni, leggiElenco } from './catalogo-condiviso.js';
import { EVENTI, ascolta } from './eventi-area.js';

const TIPOLOGIA_INTERNA = 'INTERNO_BANCO';
const LUNGHEZZA_CODICE_FISCALE = 16;

/**
 * Stesso controllo del server sul codice fiscale: sedici lettere o cifre, spazi esclusi. Il carattere di controllo
 * finale non si verifica.
 *
 * @param {string} valore testo scritto nel campo
 * @returns {string | null} che cosa correggere, oppure null se la forma è giusta
 */
export function erroreCodiceFiscale(valore) {
    const codice = String(valore ?? '').replaceAll(/\s+/g, '').toUpperCase();
    if (!codice) return 'Inserisci il codice fiscale';
    if (!/^[A-Z0-9]*$/.test(codice)) return 'Usa solo lettere e numeri';
    if (codice.length !== LUNGHEZZA_CODICE_FISCALE) {
        return `Servono ${LUNGHEZZA_CODICE_FISCALE} caratteri tra lettere e numeri: ne hai scritti ${codice.length}`;
    }
    return null;
}

/** Mostra l'errore del codice fiscale accanto al campo, togliendo quello di prima; restituisce se c'è un errore. */
function controllaCodiceFiscale(campo, anchePrimaDiScrivere = false) {
    campo.removeAttribute('aria-invalid');
    for (const errore of campo.closest?.('label')?.querySelectorAll('.picus-errore') ?? []) errore.remove();
    if (!campo.value.trim() && !anchePrimaDiScrivere) return false;
    const errore = erroreCodiceFiscale(campo.value);
    if (errore) mostraErroreSuControllo(campo, errore);
    return Boolean(errore);
}

/** Il Centro PICUS riguarda solo gli operatori interni del Banco: per gli altri la casella non compare. */
function aggiornaCentroPicus(form) {
    const interno = form.elements.tipo.value === TIPOLOGIA_INTERNA;
    const casella = form.elements.centroPicus;
    casella.disabled = !interno;
    if (!interno) casella.checked = false;
    const riga = casella.closest('label');
    if (riga) riga.hidden = !interno;
}

function applicaScelteMisure(elenco, misure) {
    if (!elenco) return;
    const selezionate = new Set(
        Array.from(elenco.querySelectorAll('input[name="misure"]:checked'), input => input.value)
    );
    elenco.replaceChildren();
    for (const misura of (Array.isArray(misure) ? misure : []).filter(m => m && m.attiva !== false)) {
        const etichetta = document.createElement('label');
        etichetta.className = 'picus-check';
        const scelta = document.createElement('input');
        scelta.type = 'checkbox';
        scelta.name = 'misure';
        scelta.value = String(misura.id);
        scelta.checked = selezionate.has(scelta.value);
        etichetta.append(scelta, ' ' + misura.dati.codice + ' · ' + misura.dati.nome);
        elenco.append(etichetta);
    }
}

/** I comuni arrivano dal catalogo: il Banco sceglie solo valori esistenti. */
function popolaComuni(form, comuni) {
    for (const comune of comuni) {
        const etichetta = comune.provincia
            ? `${comune.nome} — ${comune.cittaMetropolitana ? 'Città metropolitana di ' : 'Provincia di '}${comune.provincia}${comune.siglaProvincia ? ' (' + comune.siglaProvincia + ')' : ''}`
            : comune.nome;
        form.elements.comune.append(new Option(etichetta, comune.codice));
    }
}

/**
 * L'esito della creazione dice solo dove è andato il link di attivazione: l'account nuovo si vede già nell'elenco.
 * Se il link non è partito, il Banco lo può reinviare dall'elenco.
 */
function descriviInvito(creato) {
    if (creato.erroreInvio) return 'Account creato, ma l’email non è partita: reinvia il link dall’elenco Account.';
    if (creato.invitoInviato) return `Link di attivazione inviato a ${creato.email}.`;
    return 'Account creato. Email non inviata: in questa demo la posta è spenta.';
}

function leggiDati(form) {
    return {
        nome: form.elements.nome.value,
        cognome: form.elements.cognome.value,
        codiceFiscale: form.elements.codiceFiscale.value,
        email: form.elements.email.value,
        telefono: form.elements.telefono.value,
        comuneCodice: form.elements.comune.value,
        tipologia: form.elements.tipo.value,
        misure: Array.from(form.querySelectorAll('input[name="misure"]:checked'), scelta => Number(scelta.value)),
        centroPicus: form.elements.centroPicus.checked
    };
}

async function invia(form, esito, bottone) {
    pulisciErroriForm(form);
    const codiceFiscale = form.elements.codiceFiscale;
    if (controllaCodiceFiscale(codiceFiscale, true)) {
        codiceFiscale.focus();
        return;
    }
    const dati = leggiDati(form);
    mostraEsito(esito, '');
    try {
        const creato = await conAttesa(bottone, () => api('/api/utenze/operatori', { method: 'POST', body: dati }),
            { fatto: 'Creato' });
        if (!creato) return;
        form.reset();
        aggiornaCentroPicus(form);
        mostraEsito(esito, descriviInvito(creato), { errore: Boolean(creato.erroreInvio) });
    } catch (causa) {
        mostraEsito(esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        mostraErroriForm(form, causa.campi);
    }
}

/**
 * Il form arriva disattivato dalla pagina. Il gestore di invio viene agganciato per primo, così il browser
 * non usa mai l'invio predefinito; i campi si attivano solo quando il catalogo è caricato. Le misure seguono poi
 * ogni lettura o modifica del catalogo fatta dal Banco nella stessa pagina.
 */
export async function avviaOperatori(form = document.getElementById('nuovo-operatore')) {
    if (!form) return;
    const campi = form.querySelector('fieldset.campi-form');
    const esito = form.querySelector('.picus-esito');
    const bottone = form.querySelector('button[type="submit"]');
    let pronto = false;
    form.addEventListener('submit', event => {
        event.preventDefault();
        if (pronto) void invia(form, esito, bottone);
    });
    form.elements.tipo.addEventListener('change', () => aggiornaCentroPicus(form));
    // L'errore del codice fiscale compare lasciando il campo e sparisce appena lo si corregge.
    const codiceFiscale = form.elements.codiceFiscale;
    codiceFiscale.addEventListener('change', () => controllaCodiceFiscale(codiceFiscale));
    codiceFiscale.addEventListener('input', () => {
        if (codiceFiscale.getAttribute('aria-invalid') && !erroreCodiceFiscale(codiceFiscale.value)) {
            controllaCodiceFiscale(codiceFiscale);
        }
    });
    const sceltaMisure = form.querySelector('[data-misure] .picus-choices');
    // Un elenco pubblicato mentre questa lettura è in corso è più recente: la lettura non lo sovrascrive.
    let versioneMisure = 0;
    ascolta(EVENTI.MISURE_AGGIORNATE, misure => {
        versioneMisure++;
        applicaScelteMisure(sceltaMisure, misure);
    });
    try {
        const versioneIniziale = versioneMisure;
        const [comuni, misure] = await Promise.all([caricaComuni(), leggiElenco('/api/catalogo/misure')]);
        popolaComuni(form, comuni);
        if (versioneIniziale === versioneMisure) applicaScelteMisure(sceltaMisure, misure);
    } catch (causa) {
        esito.textContent = 'Il catalogo non è disponibile, quindi il modulo resta disattivato. ' + messaggioErrore(causa);
        return;
    }
    aggiornaCentroPicus(form);
    campi.disabled = false;
    esito.textContent = '';
    pronto = true;
}
