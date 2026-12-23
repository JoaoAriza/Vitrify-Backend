package com.joao.vitrify.outreach.queue;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.outreach.contact.ContactAttempt;
import com.joao.vitrify.outreach.contact.ContactAttemptRepository;
import com.joao.vitrify.outreach.contact.ContactService;
import com.joao.vitrify.outreach.contact.FirstContactGuard;
import com.joao.vitrify.outreach.contact.FirstContactUndone;
import com.joao.vitrify.outreach.contact.SendWindows;
import com.joao.vitrify.outreach.contact.WhatsAppLinks;
import com.joao.vitrify.outreach.queue.QueueSelector.Candidate;
import com.joao.vitrify.outreach.queue.QueueSelector.Pick;
import com.joao.vitrify.outreach.template.MessageComposer;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.FirstContactMode;
import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseMapper;
import com.joao.vitrify.showcase.video.VideoRequests;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A Fila do dia (HANDOFF §4.9): o sistema escolhe, prepara e libera; eu clico e envio.
 *
 * <p>Toda operação trava a linha da fila de hoje ({@code SELECT … FOR UPDATE}) antes de
 * olhar contagens: geração, revisão, liberação e principalmente o envio ({@link #open}), que
 * revalida a trava inteira (limite, intervalo, janelas, "não contatar", já contatado). Duas
 * abas ou uma chamada direta à API não furam o limite.
 *
 * <p>Nada depende de um processo rodando o tempo todo: cada chamada primeiro fecha os dias
 * que ficaram para trás (adiando o que não saiu) e depois libera no máximo um item — PC
 * dormindo 3 h volta liberando um por vez, nunca vários de uma vez.
 */
@Service
public class QueueService {

    private static final Map<QueueItem.Status, Integer> VIEW_RANK = Map.of(
            QueueItem.Status.LIBERADO, 0, QueueItem.Status.NA_FILA, 1, QueueItem.Status.ENVIADO, 2,
            QueueItem.Status.PULADO, 3, QueueItem.Status.ADIADO, 4);

    private final DailyQueueRepository queues;
    private final QueueItemRepository items;
    private final PoolQueries pool;
    private final ClientRepository clients;
    private final SettingsService settings;
    private final FirstContactGuard guard;
    private final ContactService contacts;
    private final ContactAttemptRepository attempts;
    private final VideoRequests videos;
    private final Clock clock;

    QueueService(DailyQueueRepository queues, QueueItemRepository items, PoolQueries pool, ClientRepository clients,
                 SettingsService settings, FirstContactGuard guard, ContactService contacts,
                 ContactAttemptRepository attempts, VideoRequests videos, Clock clock) {
        this.queues = queues;
        this.items = items;
        this.pool = pool;
        this.clients = clients;
        this.settings = settings;
        this.guard = guard;
        this.contacts = contacts;
        this.attempts = attempts;
        this.videos = videos;
        this.clock = clock;
    }

    /** O contexto de uma chamada: o mesmo "agora" do começo ao fim. */
    private record Ctx(AppSettings settings, Instant now, LocalDate date) {

        ZoneId zone() {
            return settings.ownerZone();
        }

        Instant endOfDay() {
            return date.plusDays(1).atStartOfDay(zone()).toInstant();
        }

        boolean isGenerationTime() {
            return !now.atZone(zone()).toLocalTime().isBefore(settings.getQueueGenerationTime());
        }
    }

    private Ctx ctx() {
        AppSettings current = settings.get();
        Instant now = clock.instant();
        return new Ctx(current, now, now.atZone(current.ownerZone()).toLocalDate());
    }

    // ── Leitura e manutenção ────────────────────────────────────────────────

    /**
     * A fila de hoje. Na primeira abertura depois do horário de geração (07:00), gera; com a
     * fila em andamento, libera o próximo se for a hora.
     */
    @Transactional
    public QueueDtos.Today today() {
        Ctx ctx = ctx();
        DailyQueue queue = refresh(ctx);
        return view(queue, ctx);
    }

    /** O que o agendador faz a cada poucos segundos: o mesmo que abrir a tela, sem a tela. */
    @Transactional
    public void background() {
        refresh(ctx());
    }

    private DailyQueue refresh(Ctx ctx) {
        rollover(ctx);
        if (queues.findByQueueDate(ctx.date()).isPresent()) {
            DailyQueue queue = lockToday(ctx);
            tick(queue, ctx);
            ensureVideos(queue, ctx);
            return queue;
        }
        if (!ctx.isGenerationTime()) {
            return null;
        }
        DailyQueue queue = lockOrCreate(ctx);
        fill(queue, ctx);
        return queue;
    }

    /**
     * Primeiro contato com vídeo: quem está esperando a vez precisa do vídeo pronto na hora do envio.
     * O {@link #add} já pede ao entrar; isto cobre trocar o jeito em Configurações com a fila
     * montada, e uma vitrine nova gerada depois (a mensagem vai com a mais nova).
     */
    private void ensureVideos(DailyQueue queue, Ctx ctx) {
        if (queue.isOpen() && ctx.settings().getFirstContactMode() == FirstContactMode.VIDEO) {
            pending(queue).forEach(item -> videos.requestForFirstContact(item.getClientId()));
        }
    }

    /** "Gerar fila": cria a de hoje ou completa as vagas que sobraram (depois de pular alguém). */
    @Transactional
    public QueueDtos.Today generate() {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = lockOrCreate(ctx);
        requireOpen(queue);
        fill(queue, ctx);
        tick(queue, ctx);
        return view(queue, ctx);
    }

    /** "Iniciar dia": a partir daqui o sistema libera um item por vez (gera a fila se ainda não existe). */
    @Transactional
    public QueueDtos.Today start() {
        Ctx ctx = ctx();
        rollover(ctx);
        boolean existed = queues.findByQueueDate(ctx.date()).isPresent();
        DailyQueue queue = lockOrCreate(ctx);
        requireOpen(queue);
        if (!existed) {
            fill(queue, ctx);
        }
        queue.start(ctx.now());
        tick(queue, ctx);
        return view(queue, ctx);
    }

    /** "Pausar envios de hoje": nada é liberado e nenhum primeiro contato sai até retomar. */
    @Transactional
    public QueueDtos.Today pause() {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        queue.pause();
        return view(queue, ctx);
    }

    @Transactional
    public QueueDtos.Today resume() {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        queue.resume();
        tick(queue, ctx);
        return view(queue, ctx);
    }

    // ── Revisão ─────────────────────────────────────────────────────────────

    @Transactional
    public QueueDtos.Today skip(UUID itemId, String reason) {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        QueueItem item = pendingItem(queue, itemId, "pular");
        item.skip(reason == null || reason.isBlank() ? "Pulado hoje" : reason.trim());
        clients.findById(item.getClientId()).ifPresent(Client::unqueue);
        tick(queue, ctx);
        return view(queue, ctx);
    }

    /** "Substituir": tira este e puxa o próximo elegível do pool, na mesma posição. */
    @Transactional
    public QueueDtos.Today replace(UUID itemId) {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        QueueItem item = pendingItem(queue, itemId, "substituir");
        List<QueueItem> others = items.findByQueueIdOrderByPositionAsc(queue.getId()).stream()
                .filter(i -> !i.getId().equals(item.getId())).toList();
        FirstContactGuard.DailyCount count = guard.dailyCount(ctx.settings(), ctx.now());
        List<Pick> picks = QueueSelector.select(candidates(queue, ctx), 1,
                QueueSelector.maxPerGroup(count.dailyCap(), ctx.settings().getDiversityMaxPct()), groupCounts(others));
        if (picks.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "Não há outro cliente elegível para entrar no lugar agora.");
        }
        item.skip("Substituído");
        clients.findById(item.getClientId()).ifPresent(Client::unqueue);
        add(queue, picks.getFirst().candidate(), QueueItem.Reason.SUBSTITUTO, item.getPosition(), ctx);
        tick(queue, ctx);
        return view(queue, ctx);
    }

    /** Reordenar quem está esperando (NA_FILA): posição 1 = o primeiro da fila. */
    @Transactional
    public QueueDtos.Today move(UUID itemId, int position) {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        QueueItem item = pendingItem(queue, itemId, "mover");
        if (item.getStatus() != QueueItem.Status.NA_FILA) {
            throw new ApiException(HttpStatus.CONFLICT, "Este já foi liberado: é a vez dele.");
        }
        List<QueueItem> waiting = new ArrayList<>(pending(queue).stream()
                .filter(i -> i.getStatus() == QueueItem.Status.NA_FILA).toList());
        waiting.removeIf(i -> i.getId().equals(item.getId()));
        waiting.add(Math.clamp(position - 1L, 0, waiting.size()), item);
        renumber(waiting);
        return view(queue, ctx);
    }

    /**
     * "Fixar" / "Enviar agora": põe o cliente no topo da fila de hoje, se houver vaga no limite
     * do dia. Fila cheia: o último escolhido automaticamente sai para dar a vaga (volta ao pool).
     */
    @Transactional
    public QueueDtos.Item pin(UUID clientId) {
        Ctx ctx = ctx();
        rollover(ctx);
        boolean existed = queues.findByQueueDate(ctx.date()).isPresent();
        DailyQueue queue = lockOrCreate(ctx);
        requireOpen(queue);
        if (!existed) {
            fill(queue, ctx);
        }
        Client client = clients.findById(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        Optional<QueueItem> existing = items.findByQueueIdAndClientId(queue.getId(), clientId);
        if (existing.isPresent() && existing.get().getStatus() == QueueItem.Status.ENVIADO) {
            throw new ApiException(HttpStatus.CONFLICT, "Este cliente já recebeu o primeiro contato hoje.");
        }
        List<QueueItem> pending = new ArrayList<>(pending(queue));
        if (existing.isPresent() && existing.get().isPending()) {
            QueueItem item = existing.get();
            item.pin(0);
            pending.removeIf(i -> i.getId().equals(item.getId()));
            pending.addFirst(item);
            renumber(pending);
            return itemView(item, client, ctx);
        }

        requirePinnable(client, ctx);
        FirstContactGuard.DailyCount count = guard.dailyCount(ctx.settings(), ctx.now());
        if (count.sentToday() >= count.dailyCap()) {
            throw new ApiException(HttpStatus.CONFLICT, "Limite de " + count.dailyCap()
                    + " primeiros contatos de hoje já atingido. Fica para amanhã.");
        }
        if (count.sentToday() + pending.size() >= count.dailyCap()) {
            QueueItem bumped = pending.stream()
                    .filter(i -> i.getStatus() == QueueItem.Status.NA_FILA
                            && i.getSelectionReason() != QueueItem.Reason.FIXADO)
                    .max(Comparator.comparingInt(QueueItem::getPosition))
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Sem vaga hoje: a fila está cheia de "
                            + "clientes fixados ou liberados. Pule alguém para abrir vaga."));
            pending.remove(bumped);
            items.delete(bumped);
            clients.findById(bumped.getClientId()).ifPresent(Client::unqueue);
        }

        Showcase showcase = contacts.firstContactDraft(client, ctx.settings()).showcase();
        QueueItem item;
        if (existing.isPresent()) {
            item = existing.get();
            item.pin(0);
        } else {
            PoolQueries.History history = pool.lastItemBefore(ctx.date()).get(clientId);
            item = items.save(new QueueItem(queue.getId(), clientId, showcase.getId(), 0, 0, QueueItem.Reason.FIXADO,
                    postponesOf(history)));
        }
        client.markQueued();
        requestVideo(client, ctx);
        pending.addFirst(item);
        renumber(pending);
        items.flush();
        return itemView(item, client, ctx);
    }

    // ── Envio ───────────────────────────────────────────────────────────────

    /**
     * "Abrir WhatsApp": revalida a trava inteira com a fila travada, registra o envio e
     * devolve o link da conversa (WhatsApp Web) + a mídia do jeito escolhido (o PNG ou o vídeo).
     * Recusa com 409 e o motivo (no jeito com vídeo, também enquanto o vídeo não está pronto).
     */
    @Transactional
    public QueueDtos.Opened open(UUID itemId) {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        QueueItem item = itemOfToday(queue, itemId);
        if (queue.getStatus() == DailyQueue.Status.PAUSADA) {
            throw new ApiException(HttpStatus.CONFLICT, "Os envios de hoje estão pausados. Retome a fila para enviar.");
        }
        switch (item.getStatus()) {
            case ENVIADO -> throw new ApiException(HttpStatus.CONFLICT, "Este cliente já recebeu o primeiro contato hoje.");
            case PULADO -> throw new ApiException(HttpStatus.CONFLICT,
                    "Este cliente foi tirado da fila de hoje. Fixe de novo para enviar.");
            case ADIADO -> throw new ApiException(HttpStatus.CONFLICT, "Este item é de um dia que já fechou.");
            default -> {
                // NA_FILA ou LIBERADO: segue para a trava
            }
        }
        Client client = clients.findById(item.getClientId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        ContactService.Preview preview = contacts.firstContactPreview(client, ctx.settings());
        if (!preview.canSend()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", preview.blockers()));
        }
        ContactAttempt attempt = contacts.recordFirstContact(client, preview, item.getId());
        item.markSent(preview.showcase().getId(), ctx.now());
        FirstContactMode mode = attempt.getFirstContactMode();
        return new QueueDtos.Opened(attempt.getId(), item.getId(),
                WhatsAppLinks.chat(client.getPhoneE164(), preview.message()),
                pngUrl(preview.showcase().getId(), mode),
                mode == FirstContactMode.VIDEO ? ShowcaseMapper.sendVideoUrl(preview.showcase()) : null,
                preview.message(), preview.locale(), attempt.getSentAt(), attempt.undoDeadline(),
                attempt.getFollowUpMessage(), mode);
    }

    /** "Desfazer" (até 10 s): o envio deixa de contar e o item volta a ser a vez dele. */
    @Transactional
    public QueueDtos.Today undo(UUID itemId) {
        Ctx ctx = ctx();
        rollover(ctx);
        DailyQueue queue = existingToday(ctx);
        QueueItem item = itemOfToday(queue, itemId);
        ContactAttempt attempt = attempts.findFirstByQueueItemIdAndUndoneFalseOrderBySentAtDesc(item.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Não há envio para desfazer neste item."));
        contacts.undo(attempt.getId());
        return view(queue, ctx);
    }

    /** Desfeito por qualquer tela (também pela do cliente): devolve o item e a vaga. */
    @EventListener
    void onFirstContactUndone(FirstContactUndone event) {
        if (event.queueItemId() == null) {
            return;
        }
        items.findById(event.queueItemId())
                .filter(item -> item.getStatus() == QueueItem.Status.ENVIADO)
                .ifPresent(item -> {
                    item.undoSent();
                    boolean open = queues.findById(item.getQueueId()).map(DailyQueue::isOpen).orElse(false);
                    if (open) {
                        clients.findById(event.clientId()).ifPresent(Client::markQueued);
                    } else {
                        item.postpone(); // desfeito depois da meia-noite: volta amanhã com prioridade
                    }
                });
    }

    // ── Geração ─────────────────────────────────────────────────────────────

    /** Completa a fila até o limite do dia (já descontando os enviados hoje). */
    private void fill(DailyQueue queue, Ctx ctx) {
        FirstContactGuard.DailyCount count = guard.dailyCount(ctx.settings(), ctx.now());
        queue.recordGeneration(count.dailyCap(), count.brake().active(), ctx.now());
        List<QueueItem> all = items.findByQueueIdOrderByPositionAsc(queue.getId());
        long pendingCount = all.stream().filter(QueueItem::isPending).count();
        int slots = (int) (count.dailyCap() - count.sentToday() - pendingCount);
        if (slots <= 0) {
            return;
        }
        List<Pick> picks = QueueSelector.select(candidates(queue, ctx), slots,
                QueueSelector.maxPerGroup(count.dailyCap(), ctx.settings().getDiversityMaxPct()), groupCounts(all));
        int position = all.stream().mapToInt(QueueItem::getPosition).max().orElse(0);
        for (Pick pick : picks) {
            add(queue, pick.candidate(), pick.reason(), ++position, ctx);
        }
    }

    /**
     * O pool de hoje: as regras do banco (PoolQueries) + a janela do cliente cruzando com a
     * minha disponibilidade no que resta do dia. Adiado 3 vezes fica de fora ("revisar").
     */
    private List<Candidate> candidates(DailyQueue queue, Ctx ctx) {
        List<PoolQueries.PoolClient> eligible = pool.eligible(queue.getId(),
                ContactService.firstContactPurpose(ctx.settings()));
        if (eligible.isEmpty()) {
            return List.of();
        }
        Map<UUID, PoolQueries.History> history = pool.lastItemBefore(ctx.date());
        Map<UUID, Client> byId = clients.findAllById(eligible.stream().map(PoolQueries.PoolClient::clientId).toList())
                .stream().collect(Collectors.toMap(Client::getId, Function.identity()));
        List<Candidate> candidates = new ArrayList<>();
        for (PoolQueries.PoolClient c : eligible) {
            int postpones = postponesOf(history.get(c.clientId()));
            Client client = byId.get(c.clientId());
            if (client == null || postpones > QueueSelector.MAX_AUTOMATIC_POSTPONES) {
                continue;
            }
            SendWindows windows = guard.windowsOf(client, ctx.settings());
            if (windows.between(ctx.now(), ctx.endOfDay()).isEmpty()) {
                continue; // sem sobreposição hoje: fica para quando houver
            }
            if (guard.oldSiteIsBack(client)) {
                continue; // a mensagem diria que o site não abre, e ele voltou
            }
            candidates.add(new Candidate(c.clientId(), c.category(), c.city(), c.createdAt(), c.score(), postpones));
        }
        return candidates;
    }

    private void add(DailyQueue queue, Candidate candidate, QueueItem.Reason reason, int position, Ctx ctx) {
        Client client = clients.findById(candidate.clientId()).orElseThrow();
        Showcase showcase = contacts.firstContactDraft(client, ctx.settings()).showcase();
        items.save(new QueueItem(queue.getId(), candidate.clientId(), showcase.getId(), position, candidate.score(),
                reason, candidate.postponeCount()));
        client.markQueued();
        requestVideo(client, ctx);
    }

    /**
     * Primeiro contato com vídeo: pede o vídeo de quem entra na fila (gera um por vez, na ordem da fila). Vale
     * também para quem tem o site fora do ar e vai receber só texto: dizendo que quer ver, já está pronto.
     */
    private void requestVideo(Client client, Ctx ctx) {
        if (ctx.settings().getFirstContactMode() == FirstContactMode.VIDEO) {
            videos.requestForFirstContact(client.getId());
        }
    }

    /**
     * Quantos de cada categoria + cidade já estão na fila hoje (pendentes ou enviados). Enviado para
     * número sem WhatsApp não conta: a mensagem não chegou.
     */
    private Map<String, Integer> groupCounts(List<QueueItem> queueItems) {
        List<UUID> ids = queueItems.stream()
                .filter(i -> i.isPending() || i.getStatus() == QueueItem.Status.ENVIADO)
                .map(QueueItem::getClientId).toList();
        Map<String, Integer> counts = new HashMap<>();
        for (Client client : clients.findAllById(ids)) {
            if (client.getStatus() != ClientStatus.SEM_WHATSAPP) {
                counts.merge(QueueSelector.groupOf(client.getCategory(), client.getCity()), 1, Integer::sum);
            }
        }
        return counts;
    }

    private static int postponesOf(PoolQueries.History history) {
        return history != null && history.status() == QueueItem.Status.ADIADO ? history.postponeCount() : 0;
    }

    // ── Liberação (um por vez) ──────────────────────────────────────────────

    /**
     * Com a fila em andamento e ninguém liberado: tira quem deixou de poder receber ("não
     * contatar" depois da geração, número já contatado em outro cadastro, sem WhatsApp) e
     * libera UM — entre os de janela aberta agora, o que fecha a janela mais cedo; empate,
     * a ordem da fila. Respeita o limite do dia e o intervalo mínimo.
     */
    private void tick(DailyQueue queue, Ctx ctx) {
        if (queue.getStatus() != DailyQueue.Status.EM_ANDAMENTO) {
            return;
        }
        List<QueueItem> pending = new ArrayList<>(pending(queue));
        Map<UUID, Client> byId = clientsOf(pending);
        for (QueueItem item : pending) {
            Client client = byId.get(item.getClientId());
            List<String> blockers = guard.clientBlockers(client, ctx.settings());
            if (!blockers.isEmpty()) {
                item.skip("Saiu sozinho: " + blockers.getFirst());
                client.unqueue();
            }
        }
        pending.removeIf(item -> !item.isPending());
        if (pending.stream().anyMatch(item -> item.getStatus() == QueueItem.Status.LIBERADO)) {
            return;
        }
        FirstContactGuard.DailyCount count = guard.dailyCount(ctx.settings(), ctx.now());
        if (count.sentToday() >= count.dailyCap() || count.nextAllowedAt() != null) {
            return;
        }
        record Open(QueueItem item, Instant closesAt) {
        }
        pending.stream()
                .map(item -> windowsOf(byId.get(item.getClientId()), ctx).openAt(ctx.now())
                        .map(interval -> new Open(item, interval.end())))
                .flatMap(Optional::stream)
                .min(Comparator.comparing(Open::closesAt).thenComparingInt(open -> open.item().getPosition()))
                .ifPresent(open -> open.item().release(ctx.now()));
    }

    // ── Virada do dia ───────────────────────────────────────────────────────

    /** Meia-noite no meu fuso: o que não saiu vira ADIADO (volta amanhã com prioridade) e a fila fecha. */
    private void rollover(Ctx ctx) {
        for (DailyQueue old : queues.lockOpenBefore(ctx.date())) {
            for (QueueItem item : items.findByQueueIdAndStatusIn(old.getId(), QueueItem.PENDING)) {
                item.postpone();
                clients.findById(item.getClientId()).ifPresent(Client::unqueue);
            }
            old.close(ctx.now());
        }
    }

    // ── Tela ────────────────────────────────────────────────────────────────

    private QueueDtos.Today view(DailyQueue queue, Ctx ctx) {
        FirstContactGuard.DailyCount count = guard.dailyCount(ctx.settings(), ctx.now());
        List<QueueDtos.Item> views = List.of();
        Instant nextReleaseAt = null;
        if (queue != null) {
            List<QueueItem> all = items.findByQueueIdOrderByPositionAsc(queue.getId());
            Map<UUID, Client> byId = clientsOf(all);
            views = all.stream()
                    .sorted(Comparator.comparing((QueueItem i) -> VIEW_RANK.get(i.getStatus()))
                            .thenComparingInt(QueueItem::getPosition))
                    .map(item -> itemView(item, byId.get(item.getClientId()), ctx))
                    .toList();
            nextReleaseAt = nextRelease(queue, views, count, ctx.now());
        }
        return new QueueDtos.Today(ctx.date(), queue == null ? null : queue.getStatus(),
                queue == null ? null : queue.getGeneratedAt(), queue == null ? null : queue.getStartedAt(),
                ctx.settings().getQueueGenerationTime(), ctx.zone().getId(), count.sentToday(), count.dailyCap(),
                ctx.settings().effectiveDailyCap(), count.brake().active(), count.brake().reason(),
                count.nextAllowedAt(), ctx.settings().getHourlySendCap(), count.hourlyLimited(), nextReleaseAt, views,
                review(queue, ctx));
    }

    private QueueDtos.Item itemView(QueueItem item, Client client, Ctx ctx) {
        ZoneId clientZone = guard.zoneOf(client, ctx.settings());
        SendWindows windows = guard.windowsOf(client, ctx.settings());
        Optional<SendWindows.Interval> open = windows.openAt(ctx.now());
        Instant opensAt = open.isPresent() ? null
                : windows.next(ctx.now(), FirstContactGuard.WINDOW_HORIZON).map(SendWindows.Interval::start).orElse(null);

        String message = null;
        String followUp = null;
        FirstContactMode mode = ctx.settings().getFirstContactMode();
        UUID showcaseId = item.getShowcaseId();
        String videoUrl = null;
        String videoPosterUrl = null;
        List<String> blockers = List.of();
        ContactAttempt sent = null;
        if (item.isPending()) {
            ContactService.Draft draft = contacts.firstContactDraft(client, ctx.settings());
            message = draft.message();
            followUp = draft.followUp();
            mode = draft.mode();
            if (draft.showcase() != null) {
                showcaseId = draft.showcase().getId();
            }
            if (mode == FirstContactMode.VIDEO) {
                videoUrl = ShowcaseMapper.sendVideoUrl(draft.showcase());
                videoPosterUrl = ShowcaseMapper.videoPosterUrl(draft.showcase());
            }
            List<String> all = new ArrayList<>(guard.clientBlockers(client, ctx.settings()));
            all.addAll(draft.problems());
            all.addAll(draft.videoWait());
            blockers = List.copyOf(all);
        } else if (item.getStatus() == QueueItem.Status.ENVIADO) {
            sent = attempts.findFirstByQueueItemIdAndUndoneFalseOrderBySentAtDesc(item.getId()).orElse(null);
            message = sent == null ? null : sent.getMessageRendered();
            followUp = sent == null ? null : sent.getFollowUpMessage();
            mode = sent == null ? null : sent.getFirstContactMode();
            if (mode == FirstContactMode.VIDEO && showcaseId != null) {
                // O que saiu: o vídeo daquela vitrine (o envio guarda qual foi).
                videoUrl = "/api/showcases/" + showcaseId + "/video?variant=envio";
                videoPosterUrl = "/api/showcases/" + showcaseId + "/video?variant=poster";
            }
        }
        return new QueueDtos.Item(item.getId(), client.getId(), client.getBusinessName(), client.getCategory(),
                client.getCity(), client.getCountryCode(), client.getLocale(), clientZone.getId(), item.getStatus(),
                item.getSelectionReason(), item.getPosition(), item.getPostponeCount(), item.getPriorityScore(),
                item.getReleasedAt(), item.getSentAt(), item.getSkipReason(), message, showcaseId,
                pngUrl(showcaseId, mode), videoUrl, videoPosterUrl, open.isPresent(),
                open.map(SendWindows.Interval::end).orElse(null), opensAt, windows.fromOpeningHours(),
                blockers, sent == null ? null : sent.getId(), sent == null ? null : sent.undoDeadline(),
                followUp, mode, MessageComposer.deadSiteOf(client), client.needsHoursNotice(),
                client.getGoogleMapsUri());
    }

    /** "Próximo em 2:13": quando o próximo deve ser liberado (intervalo, limite por hora e janela). */
    private static Instant nextRelease(DailyQueue queue, List<QueueDtos.Item> views,
                                       FirstContactGuard.DailyCount count, Instant now) {
        if (queue.getStatus() != DailyQueue.Status.EM_ANDAMENTO || count.sentToday() >= count.dailyCap()
                || views.stream().anyMatch(i -> i.status() == QueueItem.Status.LIBERADO)) {
            return null;
        }
        Instant earliestWindow = views.stream()
                .filter(i -> i.status() == QueueItem.Status.NA_FILA && i.blockers().isEmpty())
                .map(i -> i.windowOpen() ? now : i.windowOpensAt())
                .filter(java.util.Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        if (earliestWindow == null) {
            return null;
        }
        Instant interval = count.nextAllowedAt() == null ? now : count.nextAllowedAt();
        return earliestWindow.isAfter(interval) ? earliestWindow : interval;
    }

    /** Adiados 3 vezes que ainda poderiam entrar: só voltam se eu fixar. */
    private List<QueueDtos.Review> review(DailyQueue queue, Ctx ctx) {
        UUID queueId = queue == null ? new UUID(0, 0) : queue.getId();
        Map<UUID, PoolQueries.History> history = pool.lastItemBefore(ctx.date());
        List<UUID> ids = pool.eligible(queueId, ContactService.firstContactPurpose(ctx.settings())).stream()
                .map(PoolQueries.PoolClient::clientId)
                .filter(id -> postponesOf(history.get(id)) > QueueSelector.MAX_AUTOMATIC_POSTPONES)
                .toList();
        return clients.findAllById(ids).stream()
                .sorted(Comparator.comparing(Client::getBusinessName))
                .map(c -> new QueueDtos.Review(c.getId(), c.getBusinessName(), c.getCategory(), c.getCity(),
                        postponesOf(history.get(c.getId()))))
                .toList();
    }

    // ── Apoio ───────────────────────────────────────────────────────────────

    private DailyQueue lockOrCreate(Ctx ctx) {
        queues.createIfMissing(ctx.date());
        return lockToday(ctx);
    }

    private DailyQueue lockToday(Ctx ctx) {
        return queues.lockByDate(ctx.date()).orElseThrow();
    }

    private DailyQueue existingToday(Ctx ctx) {
        if (queues.findByQueueDate(ctx.date()).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "A fila de hoje ainda não foi gerada.");
        }
        DailyQueue queue = lockToday(ctx);
        requireOpen(queue);
        return queue;
    }

    private static void requireOpen(DailyQueue queue) {
        if (!queue.isOpen()) {
            throw new ApiException(HttpStatus.CONFLICT, "A fila deste dia já fechou.");
        }
    }

    private QueueItem itemOfToday(DailyQueue queue, UUID itemId) {
        QueueItem item = items.findById(itemId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Item da fila não encontrado."));
        if (!item.getQueueId().equals(queue.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "Este item é da fila de outro dia.");
        }
        return item;
    }

    private QueueItem pendingItem(DailyQueue queue, UUID itemId, String action) {
        QueueItem item = itemOfToday(queue, itemId);
        if (!item.isPending()) {
            throw new ApiException(HttpStatus.CONFLICT, "Só dá para " + action + " quem ainda está na fila.");
        }
        return item;
    }

    private List<QueueItem> pending(DailyQueue queue) {
        return items.findByQueueIdAndStatusIn(queue.getId(), QueueItem.PENDING).stream()
                .sorted(Comparator.comparingInt(QueueItem::getPosition))
                .toList();
    }

    private static void renumber(List<QueueItem> ordered) {
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).moveTo(i + 1);
        }
    }

    /** Fixar só quem ainda pode receber o primeiro contato (o horário fica para o envio). */
    private void requirePinnable(Client client, Ctx ctx) {
        if (client.getStatus() == ClientStatus.NOVO) {
            throw new ApiException(HttpStatus.CONFLICT, ContactService.SHOWCASE_FIRST);
        }
        if (client.getStatus() != ClientStatus.VITRINE_GERADA && client.getStatus() != ClientStatus.NA_FILA) {
            throw new ApiException(HttpStatus.CONFLICT, "Este cliente já passou do primeiro contato.");
        }
        List<String> problems = new ArrayList<>(guard.clientBlockers(client, ctx.settings()));
        problems.addAll(contacts.firstContactDraft(client, ctx.settings()).problems());
        if (!problems.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", problems));
        }
    }

    private Map<UUID, Client> clientsOf(List<QueueItem> queueItems) {
        return clients.findAllById(queueItems.stream().map(QueueItem::getClientId).toList()).stream()
                .collect(Collectors.toMap(Client::getId, Function.identity()));
    }

    private SendWindows windowsOf(Client client, Ctx ctx) {
        return guard.windowsOf(client, ctx.settings());
    }

    /** A imagem só vai no jeito com imagem. */
    private static String pngUrl(UUID showcaseId, FirstContactMode mode) {
        return showcaseId == null || mode != FirstContactMode.IMAGEM ? null
                : "/api/showcases/" + showcaseId + "/png?device=mobile";
    }
}
