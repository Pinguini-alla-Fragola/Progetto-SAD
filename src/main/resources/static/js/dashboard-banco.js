import { seguiCodaBanco } from './coda-banco.js';
import { initFigureProfessionaliBanco } from './impostazioni-figure.js';
import { initImpostazioniMonitoraggioBanco } from './impostazioni-monitoraggio.js';
import { initPrivacyBanco } from './impostazioni-privacy.js';
import { initLetturaBanco } from './impostazioni-lettura.js';
import { initAssistentiBanco } from './impostazioni-assistenti.js';
import { avviaAssistentiAccount } from './assistenti-account.js';
import { initAssistentiCollegatiBanco } from './assistenti-collegati-banco.js';
import { collegaSbloccoImpostazioni } from './sblocco-impostazioni.js';
import { initImportazioneOperatori, initImportazioneOpt } from './importazione-opt.js';
import { collegaEsportazioneAnagrafiche } from './esportazione-anagrafiche.js';
import { initOfferteLatoBanco } from './offerte-lato-banco.js';
import { collegaElencoAccountBanco } from './account-banco.js';
import { collegaModiCreazione, collegaModuloNuovaOpt } from './nuova-opt.js';
import { avviaOperatori } from './operatori.js';
import { collegaCampiComune } from './campo-comune.js';
import { collegaRicercheScelte } from './ricerca-scelte.js';
import { avviaAreaBanco } from './area-banco.js';

/**
 * Le sezioni della dashboard del Banco. Le OPT e gli operatori non scaricano questo modulo né quelli che importa.
 *
 * @returns {{sezioni: Array<[string, Function]>, rifiniture: Array<[string, Function]>}} le sezioni da avviare e,
 *     dopo le scelte, i controlli che le arricchiscono
 */
export function sezioniArea() {
    const utenti = document.getElementById('account');
    const aggiornaAccountBanco = utenti ? collegaElencoAccountBanco(utenti) : async () => {};
    const formNuovaOpt = document.getElementById('nuova-opt');
    if (formNuovaOpt) collegaModuloNuovaOpt(formNuovaOpt, aggiornaAccountBanco);
    for (const scelta of document.querySelectorAll('select[data-modo-creazione]')) collegaModiCreazione(scelta);
    return {
        sezioni: [
            ['monitoraggio', () => import('./monitoraggio-banco.js')
                .then(({ initMonitoraggioBanco }) => initMonitoraggioBanco())],
            ['sblocco delle impostazioni', () => collegaSbloccoImpostazioni()],
            ['impostazioni del monitoraggio', initImpostazioniMonitoraggioBanco],
            ['figure professionali', () => initFigureProfessionaliBanco()],
            ['conferma di lettura', initLetturaBanco],
            ['privacy dei dati', initPrivacyBanco],
            ['assistenti AI', () => initAssistentiBanco()],
            ['assistente del Banco', () => avviaAssistentiAccount()],
            ['assistenti collegati', () => initAssistentiCollegatiBanco()],
            ['registro delle operazioni', () => import('./registro-operazioni.js')
                .then(({ initRegistroOperazioni }) => initRegistroOperazioni())],
            ['richieste', () => seguiCodaBanco()],
            ['archivio degli esiti', () => import('./archivio-esiti.js')
                .then(({ initArchivioEsiti }) => initArchivioEsiti())],
            ['catalogo', () => import('./catalogo-banco.js').then(({ initCatalogoBanco }) => initCatalogoBanco())],
            ['esportazione delle anagrafiche', collegaEsportazioneAnagrafiche],
            ['importazione', () => initImportazioneOpt({ onMutazioneConfermata: () => aggiornaAccountBanco() })],
            ['importazione operatori',
                () => initImportazioneOperatori({ onMutazioneConfermata: () => aggiornaAccountBanco() })],
            ['offerte', () => initOfferteLatoBanco()],
            ['nuovo operatore', avviaOperatori]
        ],
        rifiniture: [
            ['comuni', collegaCampiComune], ['ricerca nelle scelte', collegaRicercheScelte], ['panoramica', avviaAreaBanco]
        ]
    };
}
