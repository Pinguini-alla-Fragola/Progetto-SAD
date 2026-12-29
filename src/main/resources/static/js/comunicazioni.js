import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el, pulsante } from './dom.js';
import { ElencoDestinatari, descriviDestinatario } from './elenco-destinatari.js';
import {
    messaggioErrore, mostraAttesa, mostraErroreSuControllo, mostraErroriForm, mostraEsito, pulisciErroriForm
} from './esiti-form.js';
import { communicationRows } from './communication-view.js';
import { collegaEditorVisuale } from './editor-visuale.js';
import { formattaDataOra, ilGiorno } from './formato-data.js';
import { leggiPeriodi } from './periodo-monitoraggio.js';
import { ElencoIncompleto, ElencoPaginato, leggiTutteLePagine } from './elenco-paginato.js';
import { registraErrore } from './registro-errori.js';

const DESTINATARI = '/api/comunicazioni/destinatari';
/** Pillole del modulo della comunicazione: il tipo di destinatario. */
const TIPI = [
    ['OPT', 'OPT', voce => voce.tipo === 'OPT'],
    ['OPERATORE', 'Operatori', voce => voce.tipo === 'OPERATORE']
];
const NON_INVIATO = 'non-inviato';
const NON_PRONTO = 'L’elenco dei destinatari non è ancora pronto: riprova tra un momento';
const PROMEMORIA = {
    SCHEDE: {
        titolo: 'Promemoria scheda trimestrale',
        azione: periodo => `compilare e inviare la scheda del ${periodo}`,
        tipo: 'OPERATORE',
        invii: 'operatori',
        nota: 'Il promemoria delle schede va agli operatori. All’apertura sono già scelti quelli che non l’hanno inviata.'
    },
    CONTEGGI: {
        titolo: 'Promemoria conteggi trimestrali',
        azione: periodo => `registrare i conteggi del ${periodo}`,
        tipo: 'OPT',
        invii: 'opt',
        nota: 'Il promemoria dei conteggi va alle OPT. All’apertura sono già scelte quelle che non li hanno inviati.'
    }
};
const FORMATO_SCADENZA = new Intl.DateTimeFormat('it-IT', { dateStyle: 'long', timeZone: 'UTC' });

/** Una lettura a pagine rimasta incompleta ha un messaggio proprio; il resto passa dal messaggio condiviso. */
function descriviErrore(causa) {
    return causa instanceof ElencoIncompleto ? causa.message : messaggioErrore(causa);
}

/* ---------------------------------------------------------------- modulo di invio del Banco */

/** Limiti degli allegati, scritti nel campo della pagina: quanti file e quanti MB ciascuno. */
const limitiAllegati = campo => ({ massimo: Number(campo.dataset.massimo), mb: Number(campo.dataset.massimoMb) });

const troppoPesante = (file, { mb }) => file.size > mb * 1024 * 1024;

/** Controllo anticipato sui file, per non caricare inutilmente allegati che il server rifiuterebbe. */
function problemaAllegati(files, limiti) {
    if (files.length > limiti.massimo) return `Si possono allegare al massimo ${limiti.massimo} file`;
    if (files.some(file => troppoPesante(file, limiti))) return `Ogni allegato può pesare al massimo ${limiti.mb} MB`;
    return null;
}

const FORMATO_PESO = new Intl.NumberFormat('it-IT', { maximumFractionDigits: 1 });

/** {@return il peso di un file come sulla pagina della comunicazione: byte, KB o MB con al più un decimale} */
export function pesoLeggibile(byte) {
    if (byte < 1024) return `${byte} B`;
    return byte < 1024 * 1024 ? `${FORMATO_PESO.format(byte / 1024)} KB` : `${FORMATO_PESO.format(byte / (1024 * 1024))} MB`;
}

/** {@return la sigla del formato, come sulla pagina della comunicazione: PDF, PNG, JPEG o TXT} */
export function siglaFile(nome) {
    const estensione = nome.includes('.') ? nome.slice(nome.lastIndexOf('.') + 1).toLowerCase() : '';
    if (estensione === 'jpg' || estensione === 'jpeg') return 'JPEG';
    if (estensione === 'txt') return 'TXT';
    return estensione.toUpperCase() || 'FILE';
}

/**
 * {@return se il file è lo stesso scelto di nuovo}. Nome, peso e data di modifica uguali non bastano, perché due
 * documenti diversi possono averli in comune: in quel caso si confrontano anche i byte. Un file che non si riesce a
 * leggere conta come diverso: resta in elenco e sarà l'invio a dire che non è andato.
 */
export async function stessoFile(uno, altro) {
    if (uno === altro) return true;
    if (uno.name !== altro.name || uno.size !== altro.size || uno.lastModified !== altro.lastModified) return false;
    try {
        const [primo, secondo] = await Promise.all([uno.arrayBuffer(), altro.arrayBuffer()]);
        const byteAltro = new Uint8Array(secondo);
        return new Uint8Array(primo).every((byte, indice) => byte === byteAltro[indice]);
    } catch {
        return false;
    }
}

/** {@return il testo per i file non aggiunti: troppi o troppo pesanti, con i nomi quando sono pochi} */
function nonAggiunti(troppi, pesanti, { massimo, mb }) {
    const nomi = elenco => elenco.length === 1 ? `«${elenco[0].name}» non è stato aggiunto`
        : `${elenco.length} file non sono stati aggiunti`;
    const frasi = [];
    if (pesanti.length) frasi.push(`Ogni allegato può pesare al massimo ${mb} MB: ${nomi(pesanti)}.`);
    if (troppi.length) frasi.push(`Si possono allegare al massimo ${massimo} file: ${nomi(troppi)}.`);
    return frasi.join(' ');
}

/**
 * Gli allegati del modulo di invio. Il campo file del browser, a ogni nuova scelta, sostituisce i file di prima: qui
 * invece ogni scelta si somma alle precedenti, fino al massimo della pagina, e ogni file si rimuove da solo. Il
 * campo si svuota dopo ogni scelta, così l'elenco vero è uno solo, questo, ed è quello che parte con l'invio.
 * Le scelte si esaminano una dopo l'altra, nell'ordine in cui arrivano: lo stesso file scelto di nuovo resta uno
 * ({@link stessoFile}), e l'elenco da inviare arriva dopo l'ultima scelta esaminata.
 *
 * @return {{elenco: () => Promise<File[]>, azzera: () => void} | null} null se il modulo non ha allegati
 */
export function collegaAllegati(form) {
    const campo = form.elements.files;
    const scelti = form.querySelector('[data-allegati-scelti]');
    if (!campo || !scelti) return null;
    const azione = form.querySelector('[data-allegati-azione]');
    const nota = form.querySelector('[data-allegati-nota]');
    const etichetta = campo.closest('label');
    const limiti = limitiAllegati(campo);
    const { massimo } = limiti;
    let file = [];

    const pulisciErrore = () => {
        for (const errore of etichetta?.querySelectorAll('.picus-errore') ?? []) errore.remove();
        campo.removeAttribute('aria-invalid');
    };
    const voce = allegato => {
        const sigla = el('span', siglaFile(allegato.name), 'scheda-allegato-sigla');
        sigla.setAttribute('data-tipo', sigla.textContent);
        sigla.setAttribute('aria-hidden', 'true');
        const testo = el('span', null, 'scheda-allegato-testo');
        testo.append(el('span', allegato.name, 'scheda-allegato-nome'), el('small', pesoLeggibile(allegato.size)));
        const rimuovi = pulsante('Rimuovi', () => {
            file = file.filter(altro => altro !== allegato);
            pulisciErrore();
            mostra();
            campo.focus();
        });
        rimuovi.setAttribute('aria-label', `Rimuovi ${allegato.name}`);
        const riga = el('li', null, 'allegato-scelto');
        riga.append(sigla, testo, rimuovi);
        return riga;
    };
    const mostra = () => {
        scelti.replaceChildren(...file.map(voce));
        scelti.hidden = !file.length;
        const pieno = file.length >= massimo;
        campo.disabled = pieno;
        if (azione) azione.textContent = pieno ? 'Allegati al completo' : file.length ? 'Aggiungi file' : 'Allega file';
        if (nota) {
            nota.textContent = pieno ? `Ne hai scelti ${massimo}: rimuovine uno per cambiarlo`
                : `PDF, PNG, JPEG o testo, ${file.length ? 'ancora ' + (massimo - file.length) : 'fino a ' + massimo}`;
        }
    };

    const giaScelto = async nuovo => {
        for (const presente of file) {
            if (await stessoFile(presente, nuovo)) return true;
        }
        return false;
    };
    const aggiungi = async scelta => {
        const pesanti = [];
        const troppi = [];
        for (const nuovo of scelta) {
            if (await giaScelto(nuovo)) continue;
            if (troppoPesante(nuovo, limiti)) pesanti.push(nuovo);
            else if (file.length >= massimo) troppi.push(nuovo);
            else file.push(nuovo);
        }
        mostra();
        if (pesanti.length || troppi.length) mostraErroreSuControllo(campo, nonAggiunti(troppi, pesanti, limiti));
    };
    let esame = Promise.resolve();

    campo.addEventListener('change', () => {
        pulisciErrore();
        const scelta = [...campo.files ?? []];
        campo.value = '';
        esame = esame.then(() => aggiungi(scelta));
    });
    mostra();
    return {
        elenco: async () => {
            await esame;
            return [...file];
        },
        azzera: () => {
            file = [];
            pulisciErrore();
            mostra();
        }
    };
}

/** {@return «3 OPT e 1 operatore»: quanti sono per tipo, solo i tipi presenti} */
export function quantiPerTipo(voci) {
    const opt = voci.filter(voce => voce.tipo === 'OPT').length;
    const operatori = voci.filter(voce => voce.tipo === 'OPERATORE').length;
    return [opt ? `${opt} OPT` : null, operatori ? `${operatori} ${operatori === 1 ? 'operatore' : 'operatori'}` : null]
        .filter(Boolean).join(' e ');
}

/** {@return il testo della casella che sceglie tutti quelli dei filtri} */
export function testoSelezionaTutti(numero, filtrato) {
    if (numero === 1) return filtrato ? 'Seleziona l’unico filtrato' : 'Seleziona l’unico destinatario';
    return `Seleziona tutti i ${numero}${filtrato ? ' filtrati' : ''}`;
}

/**
 * Tipo di destinatari e gruppo da inviare per gli account scelti. Tutte le OPT, o tutti gli operatori, valgono come
 * invio a tutti: la pagina della comunicazione lo dirà così. OPT e operatori insieme sono un gruppo misto.
 *
 * @param {{id: string, tipo: string}[]} scelti account scelti
 * @param {{tipo: string}[]} voci tutti gli account dell'elenco
 */
export function destinatariDaInviare(scelti, voci) {
    const quanti = tipo => scelti.filter(voce => voce.tipo === tipo).length;
    const presenti = tipo => voci.filter(voce => voce.tipo === tipo).length;
    const gruppo = scelti.map(voce => voce.id);
    const [opt, operatori] = [quanti('OPT'), quanti('OPERATORE')];
    if (opt && operatori) return { destinatariTipo: 'GRUPPO_OPT_E_OPERATORI', gruppo };
    if (opt) return opt === presenti('OPT') ? { destinatariTipo: 'TUTTE_LE_OPT', gruppo: null }
        : { destinatariTipo: 'GRUPPO_OPT', gruppo };
    return operatori === presenti('OPERATORE') ? { destinatariTipo: 'TUTTI_GLI_OPERATORI', gruppo: null }
        : { destinatariTipo: 'GRUPPO_OPERATORI', gruppo };
}

/** {@return a chi va il messaggio, come lo dice la conferma: «a tutte le OPT», «a 3 OPT e 1 operatore»} */
export function aChiVa({ destinatariTipo }, scelti) {
    if (destinatariTipo === 'TUTTE_LE_OPT') return 'a tutte le OPT';
    if (destinatariTipo === 'TUTTI_GLI_OPERATORI') return 'a tutti gli operatori';
    return 'a ' + quantiPerTipo(scelti);
}

/**
 * Elenco dei destinatari da scegliere, con la barra «Seleziona tutti i N filtrati» e quanti sono scelti in tutto,
 * anche fuori dai filtri. Le scelte restano cambiando filtri e pagine. Ogni nuova lettura dell'elenco annulla subito
 * le scelte, e l'elenco torna pronto solo con la risposta dell'ultima lettura: una risposta più vecchia non conta.
 */
function creaScelta(form, { pillole, etichettaPillole, perTipo }) {
    const riquadro = form.querySelector('[data-destinatari]');
    riquadro.querySelector('[data-destinatari-carico]')?.remove();
    const scelti = new Set();
    const tutti = el('input');
    tutti.type = 'checkbox';
    const testoTutti = el('span');
    const etichettaTutti = el('label', null, 'picus-check');
    etichettaTutti.append(tutti, ' ', testoTutti);
    const conteggio = el('p', null, 'scelta-conteggio');
    conteggio.setAttribute('role', 'status');
    const quanti = el('span');
    const togli = el('button', 'Togli tutti', 'btn btn-secondary btn-sm btn-quiet');
    togli.type = 'button';
    conteggio.append(quanti, togli);
    const barra = el('div', null, 'scelta-barra');
    barra.append(etichettaTutti, conteggio);

    const elenco = new ElencoDestinatari(riquadro, {
        pillole, etichettaPillole, barra, classeRighe: 'righe-scelta', riga, alDisegno: aggiornaBarra,
        vuoto: 'Non ci sono account attivi a cui scrivere.'
    });
    const selezionati = () => elenco.voci.filter(voce => scelti.has(voce.id));
    let ultimoConteggio = '';
    let lettura = 0;
    let pronta = false;

    function riga(voce) {
        const nodo = el('li', null, 'riga-semplice');
        const etichetta = el('label', null, 'riga-scelta');
        const casella = el('input');
        casella.type = 'checkbox';
        casella.checked = scelti.has(voce.id);
        casella.addEventListener('change', () => {
            if (casella.checked) scelti.add(voce.id);
            else scelti.delete(voce.id);
            aggiornaBarra();
        });
        const testo = el('span');
        testo.append(el('strong', voce.nome));
        const sotto = descriviDestinatario(voce);
        if (sotto) testo.append(el('span', sotto, 'sotto'));
        etichetta.append(casella, testo);
        nodo.append(etichetta);
        return nodo;
    }

    function aggiornaBarra() {
        const filtrate = elenco.filtrate;
        const tra = filtrate.filter(voce => scelti.has(voce.id)).length;
        barra.hidden = !elenco.voci.length;
        tutti.checked = filtrate.length > 0 && tra === filtrate.length;
        tutti.indeterminate = tra > 0 && tra < filtrate.length;
        tutti.disabled = !filtrate.length;
        testoTutti.textContent = testoSelezionaTutti(filtrate.length, elenco.filtrato);
        const scelte = selezionati();
        const testo = scelte.length ? `${scelte.length} ${scelte.length === 1 ? 'selezionato' : 'selezionati'}`
            : 'Nessuno selezionato';
        const dettaglio = perTipo && scelte.length ? quantiPerTipo(scelte) : '';
        // Il conteggio è uno stato letto ad alta voce: si riscrive solo quando cambia.
        if (testo + dettaglio !== ultimoConteggio) {
            ultimoConteggio = testo + dettaglio;
            const [numero, ...resto] = testo.split(' ');
            quanti.replaceChildren(...(scelte.length ? [el('strong', numero), ' ' + resto.join(' ')] : [testo]),
                ...(dettaglio ? [' ', el('span', dettaglio, 'scelta-dettaglio')] : []));
        }
        togli.hidden = !scelte.length;
    }

    tutti.addEventListener('change', () => {
        const filtrate = elenco.filtrate;
        const tuttiScelti = filtrate.every(voce => scelti.has(voce.id));
        for (const voce of filtrate) {
            if (tuttiScelti) scelti.delete(voce.id);
            else scelti.add(voce.id);
        }
        elenco.disegna();
    });
    togli.addEventListener('click', () => {
        scelti.clear();
        elenco.disegna();
        tutti.focus();
    });

    return {
        elenco,
        /** {@return il numero della nuova lettura}: le scelte si annullano e finché non arriva non si può inviare. */
        inCarica() {
            pronta = false;
            scelti.clear();
            elenco.mostraCaricamento();
            return ++lettura;
        },
        /** {@return vero se nessuna lettura è partita dopo quella indicata} */
        attuale(numero) {
            return numero === lettura;
        },
        /** {@return il numero dell'ultima lettura} */
        get lettura() {
            return lettura;
        },
        /** {@return vero se l'elenco mostrato è quello dell'ultima lettura, arrivato senza errori} */
        get pronta() {
            return pronta;
        },
        /** Elenco dell'ultima lettura: sono scelti i preselezionati, se ci sono. */
        imposta(voci, preselezionati = []) {
            const presenti = new Set(voci.map(voce => voce.id));
            for (const id of preselezionati) if (presenti.has(id)) scelti.add(id);
            elenco.imposta(voci);
            pronta = true;
        },
        selezionati,
        azzera() {
            scelti.clear();
            elenco.cancellaFiltri({ fuoco: false });
        }
    };
}

/** Account attivi che non hanno ancora inviato la scheda o i conteggi del trimestre scelto. */
async function nonHannoInviato(form, invii) {
    const trimestre = `${encodeURIComponent(form.elements.anno.value)}/${encodeURIComponent(form.elements.trimestre.value)}`;
    const inviate = await leggiTutteLePagine(`/api/monitoraggio/trimestri/${trimestre}/invii`, { tipo: invii, stato: 'inviate' });
    return new Set(inviate.map(invio => invio.id));
}

/** Il modulo della comunicazione: OPT e operatori in un solo elenco, con il tipo tra le pillole. */
function sceltaComunicazione(form) {
    const scelta = creaScelta(form, { pillole: TIPI, etichettaPillole: 'Filtra per tipo', perTipo: true });
    scelta.aggiorna = async () => {
        const lettura = scelta.inCarica();
        try {
            const voci = await api(DESTINATARI);
            if (scelta.attuale(lettura)) scelta.imposta(voci);
        } catch (causa) {
            if (scelta.attuale(lettura)) scelta.elenco.mostraProblema(descriviErrore(causa));
        }
    };
    return scelta;
}

/**
 * Il promemoria: il tipo lo decide «Cosa ricordare», e chi non ha ancora inviato nel trimestre è già scelto. Cambiando
 * dati da ricordare, anno o trimestre le scelte di prima si annullano subito e conta solo l'ultima lettura.
 */
function sceltaPromemoria(form) {
    const scelta = creaScelta(form, { pillole: [], etichettaPillole: 'Filtra per invio', perTipo: false });
    const nota = form.querySelector('[data-promemoria-nota]');
    scelta.aggiorna = async () => {
        const lettura = scelta.inCarica();
        const modello = PROMEMORIA[form.elements.datiRichiesti.value];
        nota.textContent = modello.nota;
        try {
            const periodo = /^\d{4}$/.test(form.elements.anno.value) && /^[1-4]$/.test(form.elements.trimestre.value);
            const [tutti, inviate] = await Promise.all([api(DESTINATARI),
                periodo ? nonHannoInviato(form, modello.invii) : null]);
            if (!scelta.attuale(lettura)) return;
            const voci = tutti.filter(voce => voce.tipo === modello.tipo);
            const mancanti = inviate && voci.filter(voce => !inviate.has(voce.id)).map(voce => voce.id);
            const daInviare = new Set(mancanti ?? []);
            scelta.elenco.vociPillole(mancanti ? [[NON_INVIATO, 'Non hanno inviato', voce => daInviare.has(voce.id)]] : []);
            scelta.imposta(voci, mancanti ?? []);
            scelta.elenco.premi(mancanti?.length ? NON_INVIATO : '');
        } catch (causa) {
            if (scelta.attuale(lettura)) scelta.elenco.mostraProblema(descriviErrore(causa));
        }
    };
    return scelta;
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
        const contenuto = `Vi ricordiamo di ${modello.azione(periodo)} entro ${ilGiorno(FORMATO_SCADENZA.format(data))}.\n\n`
            + 'Per assistenza, contattate il Banco.';
        oggetto.textContent = titolo;
        testo.textContent = contenuto;
        return { titolo, contenuto };
    }

    /**
     * Il periodo proposto è l'ultimo trimestre concluso secondo il server; se non arriva, i campi restano come sono.
     * Arriva dopo l'apertura del modulo, quindi chi dipende dal periodo, come la scelta di chi non ha inviato, se ne
     * accorge dal cambio del trimestre.
     */
    async function ripristinaPeriodo() {
        try {
            const { ultimo } = await leggiPeriodi();
            anno.value = String(ultimo.anno);
            trimestre.value = String(ultimo.trimestre);
            trimestre.dispatchEvent(new Event('change', { bubbles: true }));
        } catch (causa) {
            registraErrore('Ultimo trimestre concluso non disponibile', causa);
        }
        aggiornaMessaggio();
    }

    for (const campo of [anno, trimestre, scadenza]) campo.addEventListener('input', aggiornaMessaggio);
    datiRichiesti.addEventListener('change', aggiornaMessaggio);
    void ripristinaPeriodo();
    return { aggiornaMessaggio, ripristinaPeriodo };
}

/**
 * Tutti i campi viaggiano in una sola parte JSON, «dati», con la stessa forma dell'invio senza allegati: anche un
 * gruppo di 1000 account resta una parte sola. Ogni file è una parte «files». Il genere dice al server in quale
 * elenco degli inviati mostrarla, senza dedurlo dall'oggetto.
 */
function datiModulo(messaggio, destinatari, files, genere) {
    const corpo = new FormData();
    corpo.append('dati', new Blob([JSON.stringify({ ...messaggio, genere, ...destinatari })], { type: 'application/json' }));
    for (const file of files) corpo.append('files', file, file.name);
    return corpo;
}

/** Una comunicazione inviata non si modifica più: prima di inviarla si chiede conferma. */
function confermaInvio(aChi, promemoria) {
    return confermaOperazione({
        titolo: `Inviare ${promemoria ? 'il promemoria' : 'la comunicazione'} ${aChi}?`,
        testo: 'Dopo l’invio non si può modificare.',
        azione: 'Invia'
    });
}

/**
 * Invia il modulo dopo la conferma del Banco. Dal primo controllo all'esito il modulo resta disattivato: l'esame degli
 * allegati e il dialog sono asincroni, e intanto testo, file e destinatari non cambiano, così parte proprio quello che
 * il Banco ha confermato. Un secondo invio nel frattempo non apre un altro dialog. Gli errori si mostrano con il modulo
 * di nuovo attivo, perché il fuoco possa arrivare sul primo campo da correggere.
 */
async function inviaComunicazione(form, parti) {
    const { campi } = parti;
    if (campi.disabled) return;
    campi.disabled = true;
    let errori = null;
    try {
        errori = await controllaEInvia(form, parti);
    } finally {
        campi.disabled = false;
    }
    if (errori) mostraErroriForm(form, errori.campi, errori.mappa);
}

/** {@return gli errori da mostrare sui campi, oppure null se non ce ne sono o se il Banco annulla} */
async function controllaEInvia(form, { esito, modello, scelta, elenco, allegati }) {
    pulisciErroriForm(form);
    mostraEsito(esito, '');
    const messaggio = modello ? modello.aggiornaMessaggio()
        : { titolo: form.elements.titolo.value, contenuto: form.elements.contenuto.value };
    if (!messaggio) return null;
    const files = allegati ? await allegati.elenco() : [];
    const problema = allegati && problemaAllegati(files, limitiAllegati(form.elements.files));
    if (problema) return { campi: { files: problema } };
    // Mentre l'elenco si rilegge le scelte di prima non valgono più: si invia solo con l'elenco dell'ultima lettura.
    if (!scelta.pronta) return { campi: { gruppo: NON_PRONTO } };
    const scelti = scelta.selezionati();
    if (!scelti.length) return { campi: { gruppo: 'Scegli almeno un destinatario' } };
    const lettura = scelta.lettura;
    const destinatari = destinatariDaInviare(scelti, scelta.elenco.voci);
    if (!await confermaInvio(aChiVa(destinatari, scelti), Boolean(modello))) return null;
    if (!scelta.attuale(lettura)) return { campi: { gruppo: NON_PRONTO } };
    const corpo = datiModulo(messaggio, destinatari, files, modello ? 'PROMEMORIA' : 'COMUNICAZIONE');
    mostraAttesa(esito, 'Invio');
    try {
        const dati = await api('/api/comunicazioni', { method: 'POST', body: corpo });
        form.reset();
        allegati?.azzera();
        void modello?.ripristinaPeriodo();
        scelta.azzera();
        await scelta.aggiorna();
        mostraEsito(esito, dati.destinatari === 1
            ? 'Comunicazione inviata a 1 destinatario.'
            : 'Comunicazione inviata a ' + dati.destinatari + ' destinatari.');
        elenco.vaiA(0);
        return null;
    } catch (causa) {
        mostraEsito(esito, descriviErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        // Tipo e gruppo li sceglie l'elenco: i loro errori vanno sui destinatari.
        return { campi: causa.campi, mappa: { destinatariTipo: 'gruppo' } };
    }
}

/**
 * Il modulo arriva disattivato dalla pagina: il gestore di invio viene agganciato per primo, così il browser non
 * usa mai l'invio predefinito, e i campi si attivano solo quando tutto è pronto.
 */
function avviaModulo(form, elenco, modello) {
    const campi = form.querySelector('fieldset.campi-form');
    const scelta = modello ? sceltaPromemoria(form) : sceltaComunicazione(form);
    const parti = {
        esito: form.querySelector('.form-submit .picus-esito'), campi, modello, scelta, elenco,
        allegati: collegaAllegati(form)
    };
    // Il testo della comunicazione si scrive come in un programma di videoscrittura; il promemoria ha un testo già pronto.
    collegaEditorVisuale(form.querySelector('[data-editor-visuale]'));
    form.addEventListener('submit', evento => {
        evento.preventDefault();
        void inviaComunicazione(form, parti);
    });
    if (modello) {
        // Cambiando dati da ricordare, anno o trimestre cambia anche chi non ha ancora inviato. L'anno si rilegge a
        // ogni cifra, come il testo del promemoria: non resta mai la selezione di un altro periodo.
        for (const [nome, evento] of [['datiRichiesti', 'change'], ['anno', 'input'], ['trimestre', 'change']]) {
            form.elements[nome].addEventListener(evento, () => void scelta.aggiorna());
        }
    }
    void scelta.aggiorna();
    campi.disabled = false;
    mostraEsito(parti.esito, '');
}

/* ---------------------------------------------------------------- avvio */

/**
 * Filtri degli elenchi delle comunicazioni: i destinatari per il Banco, la ricezione per chi le riceve. Le voci dei
 * destinatari sono i valori di ComunicazioniApi.TipoDestinatari; «Tutti» lo aggiunge l'elenco e vale nessun filtro.
 */
export const FILTRO_DESTINATARI = {
    chiave: 'destinatari', etichetta: 'Destinatari', voci: [['TUTTE_LE_OPT', 'Tutte le OPT'],
        ['GRUPPO_OPT', 'Gruppo di OPT'], ['TUTTI_GLI_OPERATORI', 'Tutti gli operatori'],
        ['GRUPPO_OPERATORI', 'Gruppo di operatori'], ['GRUPPO_OPT_E_OPERATORI', 'OPT e operatori']]
};
const FILTRO_ALLEGATI = { chiave: 'allegati', etichetta: 'Allegati', voci: [['con', 'Con allegati'], ['senza', 'Senza allegati']] };
const FILTRO_RICEZIONE = {
    chiave: 'ricezione', etichetta: 'Ricezione', voci: [['da-confermare', 'Da confermare'], ['confermata', 'Confermata']]
};

/**
 * Elenco delle comunicazioni chiesto al server una pagina alla volta, con ricerca e filtri su tutto lo storico. Con
 * «genere» l'elenco delle inviate contiene solo le comunicazioni o solo i promemoria.
 *
 * @param {HTMLElement} contenitore posto dell'elenco
 * @param {{banco: boolean, genere?: string}} opzioni il Banco vede le inviate, gli altri le ricevute
 * @returns {ElencoPaginato}
 */
export function elencoComunicazioni(contenitore, { banco, genere = '' }) {
    const promemoria = genere === 'promemoria';
    const indirizzo = banco ? '/api/comunicazioni/inviate?' : '/api/comunicazioni/ricevute?';
    return new ElencoPaginato(contenitore, {
        leggi: async (parametri, opzioni) => {
            if (genere) parametri.set('genere', genere);
            const pagina = await api(indirizzo + parametri, opzioni);
            return { ...pagina, righe: communicationRows(pagina.elementi, { banco, formatDate: formattaDataOra }) };
        },
        cercaEtichetta: 'Cerca comunicazioni',
        segnaposto: 'Oggetto, testo o nome allegato',
        filtri: banco ? [FILTRO_DESTINATARI, FILTRO_ALLEGATI] : [FILTRO_ALLEGATI, FILTRO_RICEZIONE],
        nomi: promemoria ? ['promemoria', 'promemoria'] : ['comunicazione', 'comunicazioni'],
        vuoto: promemoria ? 'Nessun promemoria inviato.' : 'Nessuna comunicazione.',
        // Ricerca e filtri restano in vista anche con poche comunicazioni, come prima dell'elenco comune.
        sogliaStrumenti: 0
    });
}

/**
 * Elenchi delle comunicazioni e dei promemoria e, per il Banco, i moduli per scriverne di nuovi. Ogni riga apre la
 * pagina della comunicazione.
 */
export function avviaComunicazioni(contenitore = document.getElementById('messaggi')) {
    if (!contenitore) return;
    const banco = document.body.dataset.area === 'banco';
    const elenco = elencoComunicazioni(contenitore, { banco, genere: banco ? 'comunicazioni' : '' });
    const contenitorePromemoria = document.getElementById('promemoria-inviati');
    const elencoPromemoria = contenitorePromemoria
        && elencoComunicazioni(contenitorePromemoria, { banco, genere: 'promemoria' });
    const elenchi = [elenco, elencoPromemoria].filter(Boolean);
    // Chi apre la sezione vede subito anche le comunicazioni arrivate dopo il caricamento della pagina.
    document.querySelector('.area-nav a[href="#comunicazioni"]')?.addEventListener('click', () => {
        for (const voce of elenchi) void voce.carica();
    });
    // Una comunicazione nuova, una conferma di lettura o un ritiro (#441): gli elenchi si rileggono da soli.
    // Il primo caricamento parte quando il server segue già la pagina, così all'apertura ogni elenco si legge una volta.
    iscrivi('comunicazioni', occasione => Promise.all(elenchi.map(voce => voce.aggiorna(occasione))), {
        primaLettura: ({ rilancia }) => Promise.all(elenchi.map(voce => voce.carica(false, { rilancia })))
    });
    if (banco) {
        const form = document.getElementById('comunicazione');
        const promemoria = document.getElementById('comunicazione-promemoria');
        if (form) avviaModulo(form, elenco);
        if (promemoria) avviaModulo(promemoria, elencoPromemoria ?? elenco, avviaModelloPromemoria(promemoria));
    }
}
