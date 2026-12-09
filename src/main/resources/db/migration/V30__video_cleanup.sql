-- V30 — limpeza dos vídeos (pedido do dono em 09/12/2026).
-- Com o primeiro contato com vídeo, a Fila gera ~20 vídeos por dia, de ~23 MB cada (master 11 MB +
-- envio 12 MB). Daqui em diante:
--   * o master.mp4 é apagado assim que o envio e a capa saem dele (video_master_path fica nulo);
--   * de quem saiu do funil (recusou, sem resposta, sem WhatsApp, "não contatar") há mais de um dia,
--     o vídeo inteiro é apagado e a vitrine volta a "sem vídeo". "Gerar vídeo" faz de novo, igual.
-- Esta coluna guarda quando a limpeza apagou, para a tela explicar por que o vídeo sumiu.
alter table showcase add column video_discarded_at timestamptz;
