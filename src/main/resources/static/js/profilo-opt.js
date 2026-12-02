/**
 * Sede e foto profilo dell'OPT, dalla sezione Profilo. La sede si salva come via e numero civico: il server la
 * colloca sulla mappa del Banco. La foto si carica appena scelta e diventa l'icona dell'OPT sulla mappa.
 */
import { api } from './area-client.js';
import { mostraEsito, pulisciErroriForm, mostraErroreSuControllo } from './esiti-form.js';
import { urlFotoOpt } from './mappa-sedi.js';

const URL_SEDE = '/api/opt/profilo/sede';
const URL_FOTO = '/api/opt/profilo/foto';
const MASSIMO_BYTE_FOTO = 2 * 1024 * 1024;

/**
 * @param {Document} [doc]
 * @param {{api?: typeof api}} [dipendenze] sostituibili nei test
 */
export async function collegaProfiloOpt(doc = document, { api: chiamata = api } = {}) {
    const moduloSede = doc.getElementById('modulo-sede-opt');
    const moduloFoto = doc.getElementById('modulo-foto-opt');
    if (!moduloSede && !moduloFoto) return;
    const optId = moduloSede?.dataset.optId || '';
    const campoIndirizzo = moduloSede?.elements.namedItem('indirizzo');
    const esitoSede = moduloSede?.querySelector('.picus-esito');
    const esitoFoto = moduloFoto?.querySelector('.picus-esito');
    const anteprima = moduloFoto?.querySelector('.profilo-foto-anteprima img');
    const segnoTestata = doc.getElementById('profilo-segno-opt');
    const sceltaFoto = moduloFoto?.elements.namedItem('foto');
    const rimuovi = moduloFoto?.querySelector('[data-rimuovi-foto]');

    const mostraFoto = versione => {
        const url = versione != null && optId ? urlFotoOpt(optId, versione) : '';
        if (anteprima) {
            anteprima.hidden = !url;
            if (url) anteprima.src = url;
            else anteprima.removeAttribute('src');
        }
        if (rimuovi) rimuovi.hidden = !url;
        if (segnoTestata) {
            segnoTestata.querySelector('img')?.remove();
            segnoTestata.classList.toggle('profilo-segno-foto', Boolean(url));
            if (url) {
                const foto = doc.createElement('img');
                foto.src = url;
                foto.alt = '';
                segnoTestata.prepend(foto);
            }
        }
    };

    const aggiorna = sede => {
        if (campoIndirizzo && sede?.indirizzo) campoIndirizzo.value = sede.indirizzo;
        mostraFoto(sede?.fotoVersione ?? null);
    };

    moduloSede?.addEventListener('submit', async event => {
        event.preventDefault();
        pulisciErroriForm(moduloSede);
        const indirizzo = campoIndirizzo.value.trim();
        if (indirizzo.length < 5) {
            mostraErroreSuControllo(campoIndirizzo, 'Indica via e numero civico della sede');
            campoIndirizzo.focus();
            return;
        }
        const invio = moduloSede.querySelector('button[type="submit"]');
        invio.disabled = true;
        mostraEsito(esitoSede, 'Cerchiamo l’indirizzo sulla mappa…');
        try {
            aggiorna(await chiamata(URL_SEDE, { method: 'PUT', body: { indirizzo } }));
            mostraEsito(esitoSede, 'Sede salvata: il Banco ti vede in questo punto sulla mappa.');
        } catch (causa) {
            const messaggio = causa.campi?.indirizzo;
            if (messaggio) {
                mostraEsito(esitoSede, '');
                mostraErroreSuControllo(campoIndirizzo, messaggio);
                campoIndirizzo.focus();
            } else {
                mostraEsito(esitoSede, causa.message, { errore: true, mostraLogin: causa.stato === 401 });
            }
        } finally {
            invio.disabled = false;
        }
    });

    sceltaFoto?.addEventListener('change', async () => {
        const file = sceltaFoto.files?.[0];
        if (!file) return;
        if (!['image/png', 'image/jpeg'].includes(file.type)) {
            mostraEsito(esitoFoto, 'Usa un’immagine PNG o JPEG.', { errore: true });
        } else if (file.size > MASSIMO_BYTE_FOTO) {
            mostraEsito(esitoFoto, 'L’immagine supera i 2 MB.', { errore: true });
        } else {
            const dati = new FormData();
            dati.append('foto', file);
            mostraEsito(esitoFoto, 'Caricamento della foto…');
            try {
                aggiorna(await chiamata(URL_FOTO, { method: 'PUT', body: dati }));
                mostraEsito(esitoFoto, 'Foto aggiornata.');
            } catch (causa) {
                mostraEsito(esitoFoto, causa.campi?.foto || causa.message, { errore: true, mostraLogin: causa.stato === 401 });
            }
        }
        sceltaFoto.value = '';
    });

    rimuovi?.addEventListener('click', async () => {
        rimuovi.disabled = true;
        try {
            aggiorna(await chiamata(URL_FOTO, { method: 'DELETE' }));
            mostraEsito(esitoFoto, 'Foto rimossa: sulla mappa torna l’icona predefinita.');
            sceltaFoto?.closest('label')?.focus?.();
        } catch (causa) {
            mostraEsito(esitoFoto, causa.message, { errore: true, mostraLogin: causa.stato === 401 });
        } finally {
            rimuovi.disabled = false;
        }
    });

    try {
        const sede = await chiamata(URL_SEDE);
        aggiorna(sede);
        if (moduloSede && !sede?.indirizzo) {
            mostraEsito(esitoSede, 'Indica via e numero civico della sede nel tuo comune: finché non la salvi, il Banco non ti vede sulla mappa.');
        }
    } catch (causa) {
        mostraEsito(esitoSede, causa.message, { errore: true, mostraLogin: causa.stato === 401 });
    }
}
