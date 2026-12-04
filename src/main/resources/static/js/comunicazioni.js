import { api, ErroreHttp } from './area-client.js';
import { ElencoComunicazioni, ultimaRichiesta } from './elenco-comunicazioni.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';
import { ElencoIncompleto, leggiTutteLePagine } from './elenco-paginato.js';

const MESSAGGIO_RETE = 'Connessione non disponibile. Riprova tra poco.';
const MASSIMO_ALLEGATI = 5;
const DIMENSIONE_MASSIMA = 5 * 1024 * 1024;
/** Scelta della pagina: all’invio diventa un normale gruppo di operatori. */
const SENZA_SCHEDA = 'SENZA_SCHEDA';
const TIPI_GRUPPO = new Set(['GRUPPO_OPT', 'GRUPPO_OPERATORI', SENZA_SCHEDA]);
const PROMEMORIA = {
    SCHEDE: {
        titolo: 'Promemoria scheda trimestrale',
        azione: periodo => `compilare e inviare la scheda del ${periodo}`,
        destinatari: [['TUTTI_GLI_OPERATORI', 'Tutti gli operatori'], [SENZA_SCHEDA, 'Chi non ha inviato la scheda'],
            ['GRUPPO_OPERATORI', 'Un gruppo di operatori']],
        scelta: 'Scegli gli operatori'
    },
    CONTEGGI: {
        titolo: 'Promemoria conteggi trimestrali',
        azione: periodo => `registrare i conteggi del ${periodo}`,
        destinatari: [['TUTTE_LE_OPT', 'Tutte le OPT'], ['GRUPPO_OPT', 'Un gruppo di OPT']],
        scelta: 'Scegli le OPT'
    }
};
const FORMATO_SCADENZA = new Intl.DateTimeFormat('it-IT', { dateStyle: 'long', timeZone: 'UTC' });

function messaggioErrore(causa) {
    return causa instanceof ErroreHttp || causa instanceof ElencoIncompleto ? causa.message : MESSAGGIO_RETE;
}

function mostraProblema(contenitore, testo) {
    const paragrafo = document.createElement('p');
    paragrafo.className = 'picus-esito picus-errore';
    paragrafo.textContent = testo;
    contenitore.replaceChildren(paragrafo);
}

/* ---------------------------------------------------------------- modulo di invio del Banco */

function pulisciErrori(form) {
    for (const nodo of form.querySelectorAll('.picus-errore')) nodo.remove();
    for (const nodo of form.querySelectorAll('[aria-invalid]')) nodo.removeAttribute('aria-invalid');
}

/** Un gruppo di scelte si riconosce dall'attributo data-<nome>; gli altri campi dal nome. */
function trovaControllo(form, nome) {
    return form.querySelector('[data-' + nome + ']') ?? form.elements.namedItem(nome);
}

function mostraErrori(form, campi) {
    for (const [nome, messaggio] of Object.entries(campi)) {
        const controllo = trovaControllo(form, nome);
        if (!controllo) continue;
        const errore = document.createElement('span');
        errore.className = 'picus-errore';
        errore.setAttribute('role', 'alert');
        errore.textContent = messaggio;
        (controllo.closest('label, .campo') ?? controllo).append(errore);
        if (controllo.matches('input, select, textarea')) controllo.setAttribute('aria-invalid', 'true');
    }
}

/** Controllo anticipato sui file, per non caricare inutilmente allegati che il server rifiuterebbe. */
function problemaAllegati(files) {
    if (files.length > MASSIMO_ALLEGATI) return 'Si possono allegare al massimo ' + MASSIMO_ALLEGATI + ' file';
    if ([...files].some(file => file.size > DIMENSIONE_MASSIMA)) return 'Ogni allegato può pesare al massimo 5 MB';
    return null;
}

/** Operatori attivi che non hanno ancora inviato la scheda del trimestre scelto. */
async function operatoriSenzaScheda(form) {
    const periodo = { anno: form.elements.anno.value, trimestre: form.elements.trimestre.value };
    const [operatori, schede] = await Promise.all([
        api('/api/comunicazioni/destinatari?tipo=GRUPPO_OPERATORI'),
        leggiTutteLePagine('/api/monitoraggio/schede-operatore/ricevute', periodo)
    ]);
    const inviate = new Set(schede.map(scheda => scheda.operatoreId));
    return operatori.filter(operatore => !inviate.has(operatore.id));
}

/**
 * Mostra gli account da scegliere per il gruppo selezionato. Se il Banco cambia gruppo mentre una lettura è in
 * corso, conta solo l'ultima: le risposte precedenti, anche di errore, vengono scartate e non toccano le scelte.
 */
function creaScelteGruppo(form) {
    const gruppo = form.querySelector('[data-destinatari]');
    const scelte = gruppo.querySelector('.picus-choices');
    const nuovaRichiesta = ultimaRichiesta();

    return async function aggiorna() {
        const attuale = nuovaRichiesta();
        const tipo = form.elements.destinatariTipo.value;
        scelte.replaceChildren();
        const perGruppo = TIPI_GRUPPO.has(tipo);
        gruppo.hidden = !perGruppo;
        gruppo.disabled = !perGruppo;
        if (!perGruppo) {
            gruppo.removeAttribute('aria-busy');
            return;
        }
        gruppo.setAttribute('aria-busy', 'true');
        try {
            const account = tipo === SENZA_SCHEDA ? await operatoriSenzaScheda(form)
                : await api('/api/comunicazioni/destinatari?tipo=' + encodeURIComponent(tipo));
            if (!attuale()) return;
            scelte.replaceChildren(...account.map(voce => {
                const etichetta = document.createElement('label');
                etichetta.className = 'picus-check';
                const scelta = document.createElement('input');
                scelta.type = 'checkbox';
                scelta.name = 'gruppo';
                scelta.value = voce.id;
                scelta.checked = tipo === SENZA_SCHEDA;
                etichetta.append(scelta, ' ' + voce.nome);
                return etichetta;
            }));
            if (!account.length) {
                mostraProblema(scelte, tipo === SENZA_SCHEDA
                    ? 'Tutti gli operatori attivi hanno inviato la scheda.' : 'Non ci sono account attivi da scegliere.');
            }
        } catch (causa) {
            if (attuale()) mostraProblema(scelte, messaggioErrore(causa));
        } finally {
            if (attuale()) gruppo.removeAttribute('aria-busy');
        }
    };
}

function avviaModelloPromemoria(form) {
    const { anno, trimestre, scadenza, datiRichiesti } = form.elements;
    const messaggio = form.querySelector('[data-promemoria-messaggio]');
    const oggetto = messaggio.querySelector('[data-promemoria-titolo]');
    const testo = messaggio.querySelector('[data-promemoria-testo]');

    function aggiornaMessaggio() {
        const annoScelto = Number(anno.value);
        const data = new Date(scadenza.value + 'T00:00:00Z');
        const valido = Number.isInteger(annoScelto) && annoScelto >= 2000 && annoScelto <= 9999
            && /^[1-4]$/.test(trimestre.value) && /^\d{4}-\d{2}-\d{2}$/.test(scadenza.value)
            && !Number.isNaN(data.getTime());
        messaggio.hidden = !valido;
        if (!valido) {
            oggetto.textContent = testo.textContent = '';
            return null;
        }
        const periodo = `${trimestre.value}º trimestre ${annoScelto}`;
        const modello = PROMEMORIA[datiRichiesti.value];
        const titolo = `${modello.titolo} – ${periodo}`;
        const contenuto = `Vi ricordiamo di ${modello.azione(periodo)} entro il ${FORMATO_SCADENZA.format(data)}.\n\n`
            + 'Per assistenza, contattate il Banco.';
        oggetto.textContent = titolo;
        testo.textContent = contenuto;
        return { titolo, contenuto };
    }

    function ripristinaPeriodo() {
        const periodo = ultimoTrimestreConcluso();
        anno.value = String(periodo.anno);
        trimestre.value = String(periodo.trimestre);
        aggiornaMessaggio();
    }

    /** I destinatari dipendono dai dati da ricordare: operatori per le schede, OPT per i conteggi. */
    function aggiornaDestinatari() {
        const { destinatari, scelta } = PROMEMORIA[datiRichiesti.value];
        const tipo = form.elements.destinatariTipo;
        tipo.replaceChildren(...destinatari.map(([valore, nome]) => new Option(nome, valore)));
        tipo.value = destinatari[0][0];
        form.querySelector('[data-gruppo-titolo]').textContent = scelta;
        tipo.dispatchEvent(new Event('change', { bubbles: true }));
    }

    for (const campo of [anno, trimestre, scadenza]) campo.addEventListener('input', aggiornaMessaggio);
    datiRichiesti.addEventListener('change', () => {
        aggiornaDestinatari();
        aggiornaMessaggio();
    });
    // Cambiando trimestre cambia anche chi non ha ancora inviato la scheda.
    for (const campo of [anno, trimestre]) {
        campo.addEventListener('change', () => {
            if (form.elements.destinatariTipo.value === SENZA_SCHEDA) {
                form.elements.destinatariTipo.dispatchEvent(new Event('change', { bubbles: true }));
            }
        });
    }
    ripristinaPeriodo();
    return { aggiornaMessaggio, ripristinaPeriodo, aggiornaDestinatari };
}

/**
 * Tutti i campi viaggiano in una sola parte JSON, «dati», con la stessa forma dell'invio senza allegati: anche un
 * gruppo di 1000 account resta una parte sola. Ogni file è una parte «files». Il genere dice al server in quale
 * elenco degli inviati mostrarla, senza dedurlo dall'oggetto.
 */
function datiModulo(form, messaggio, files, genere) {
    const destinatariTipo = form.elements.destinatariTipo.value;
    const dati = {
        ...messaggio,
        genere,
        destinatariTipo: destinatariTipo === SENZA_SCHEDA ? 'GRUPPO_OPERATORI' : destinatariTipo,
        gruppo: TIPI_GRUPPO.has(destinatariTipo)
            ? [...form.querySelectorAll('[data-destinatari] input[name="gruppo"]:checked')].map(scelta => scelta.value)
            : null
    };
    const corpo = new FormData();
    corpo.append('dati', new Blob([JSON.stringify(dati)], { type: 'application/json' }));
    for (const file of files) corpo.append('files', file, file.name);
    return corpo;
}

async function inviaComunicazione(form, { esito, campi, modello, aggiornaGruppo, elenco }) {
    if (campi.disabled) return;
    pulisciErrori(form);
    esito.textContent = '';
    const messaggio = modello ? modello.aggiornaMessaggio()
        : { titolo: form.elements.titolo.value, contenuto: form.elements.contenuto.value };
    if (!messaggio) return;
    const files = form.elements.files?.files ?? [];
    const problema = problemaAllegati(files);
    if (problema) {
        mostraErrori(form, { files: problema });
        return;
    }
    const corpo = datiModulo(form, messaggio, files, modello ? 'PROMEMORIA' : 'COMUNICAZIONE');
    campi.disabled = true;
    esito.textContent = 'Invio in corso…';
    try {
        const dati = await api('/api/comunicazioni', { method: 'POST', body: corpo });
        form.reset();
        modello?.ripristinaPeriodo();
        modello?.aggiornaDestinatari();
        await aggiornaGruppo();
        esito.textContent = dati.destinatari === 1
            ? 'Comunicazione inviata a 1 destinatario.'
            : 'Comunicazione inviata a ' + dati.destinatari + ' destinatari.';
        elenco.vaiA(0);
    } catch (causa) {
        esito.textContent = messaggioErrore(causa);
        mostraErrori(form, causa.campi ?? {});
    } finally {
        campi.disabled = false;
    }
}

/**
 * Il modulo arriva disattivato dalla pagina: il gestore di invio viene agganciato per primo, così il browser non
 * usa mai l'invio predefinito, e i campi si attivano solo quando tutto è pronto.
 */
function avviaModulo(form, elenco, modello) {
    const campi = form.querySelector('fieldset.campi-form');
    const parti = {
        esito: form.querySelector('.form-submit .picus-esito'),
        campi,
        modello,
        aggiornaGruppo: creaScelteGruppo(form),
        elenco
    };
    form.addEventListener('submit', evento => {
        evento.preventDefault();
        inviaComunicazione(form, parti);
    });
    form.elements.destinatariTipo.addEventListener('change', parti.aggiornaGruppo);
    parti.aggiornaGruppo();
    campi.disabled = false;
    parti.esito.textContent = '';
}

/* ---------------------------------------------------------------- avvio */

const contenitore = document.getElementById('messaggi');
if (contenitore) {
    const banco = document.body.dataset.area === 'banco';
    const elenco = new ElencoComunicazioni(contenitore, { banco, genere: banco ? 'comunicazioni' : '' });
    const contenitorePromemoria = document.getElementById('promemoria-inviati');
    const elencoPromemoria = contenitorePromemoria
        && new ElencoComunicazioni(contenitorePromemoria, { banco, genere: 'promemoria' });
    const elenchi = [elenco, elencoPromemoria].filter(Boolean);
    for (const voce of elenchi) void voce.carica();
    // Chi apre la sezione vede subito anche le comunicazioni arrivate dopo il caricamento della pagina.
    document.querySelector('.area-nav a[href="#comunicazioni"]')?.addEventListener('click', () => {
        for (const voce of elenchi) void voce.carica();
    });
    if (banco) {
        const form = document.getElementById('comunicazione');
        const promemoria = document.getElementById('comunicazione-promemoria');
        if (form) avviaModulo(form, elenco);
        if (promemoria) avviaModulo(promemoria, elencoPromemoria ?? elenco, avviaModelloPromemoria(promemoria));
    }
}
