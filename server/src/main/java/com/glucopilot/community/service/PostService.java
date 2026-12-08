package com.glucopilot.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.community.dto.CommunityDtos;
import com.glucopilot.community.event.PostSubmittedEvent;
import com.glucopilot.community.entity.Comment;
import com.glucopilot.community.entity.Post;
import com.glucopilot.community.entity.PostLike;
import com.glucopilot.community.mapper.CommentMapper;
import com.glucopilot.community.mapper.PostLikeMapper;
import com.glucopilot.community.mapper.PostMapper;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import com.glucopilot.reward.service.PointsService;
import com.glucopilot.system.service.AuditLogService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

/**
 * 糖友社区帖子服务。
 *
 * <h3>发帖主链路</h3>
 * <pre>
 *   落库(PENDING) -> 内容审核(规则 + 模型) -> 回写 status/auditScore/auditReason -> 提交后发积分
 * </pre>
 * 先落库再审核有两个好处：审核耗时（模型最长 3s）不会丢用户内容；
 * 且审核服务异常时帖子仍在库里，运营可以事后捞出来人工处理。
 *
 * <h3>并发考量</h3>
 * <ul>
 *   <li>浏览量 / 点赞数 / 评论数全部走 {@code UPDATE ... SET x = x + 1}，杜绝「先读后写」的丢失更新；</li>
 *   <li>点赞依赖 {@code post_like(post_id, patient_id)} 唯一索引兜底，双击/并发重复请求幂等；</li>
 *   <li>作者信息批量查询（IN 一次），避免帖子列表出现 N+1 查询。</li>
 * </ul>
 */
@Slf4j
@Service
public class PostService {

    /** PENDING：已落库、等待审核。对 sweeper 可见，避免两处各写一个字面量 */
    public static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_PUBLISHED = "PUBLISHED";
    private static final String STATUS_REJECTED = "REJECTED";
    private static final String AUDIT_SOURCE_AI = "AI";
    private static final String AUDIT_SOURCE_MANUAL = "MANUAL";

    private static final long DEFAULT_PAGE_SIZE = 10L;

    /** 只接受本服务文件接口产出的图片地址，与 FileProperties.publicPrefix 保持一致 */
    private static final String FILE_PREFIX = "/api/v1/files/";

    /** 单帖图片上限，与前端上传器保持一致 */
    private static final int MAX_IMAGES = 9;
    private static final long MAX_PAGE_SIZE = 100L;
    private static final int AUDIT_REASON_MAX_LENGTH = 255;

    /** 热度公式里浏览量的权重：浏览是弱互动，只给 0.1 分。 */
    private static final BigDecimal VIEW_WEIGHT = new BigDecimal("0.1");
    private static final BigDecimal LIKE_WEIGHT = BigDecimal.valueOf(3);
    private static final BigDecimal COMMENT_WEIGHT = BigDecimal.valueOf(5);

    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final PostLikeMapper postLikeMapper;
    private final PatientMapper patientMapper;
    private final ContentModerationService moderationService;
    private final PointsService pointsService;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    public PostService(PostMapper postMapper,
                       CommentMapper commentMapper,
                       PostLikeMapper postLikeMapper,
                       PatientMapper patientMapper,
                       ContentModerationService moderationService,
                       PointsService pointsService,
                       AuditLogService auditLogService,
                       ObjectMapper objectMapper,
                       ApplicationEventPublisher eventPublisher) {
        this.postMapper = postMapper;
        this.commentMapper = commentMapper;
        this.postLikeMapper = postLikeMapper;
        this.patientMapper = patientMapper;
        this.moderationService = moderationService;
        this.pointsService = pointsService;
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
    }

    // ==================================================================
    // 患者端：发布 / 列表 / 详情
    // ==================================================================

    /**
     * 发布帖子：先落库为 PENDING，再同步审核并回写结论。
     *
     * <p>审核结果直接决定 {@code status}：通过则立即可见；转人工则等待运营审核；
     * 拒绝则把 {@code auditReason} 返回给前端，用户改完可以重新发。</p>
     *
     * <p>积分在<b>事务提交后</b>发放（见 {@link #awardPostPointsAfterCommit}）：
     * 积分是独立账本，不能让记账失败把「发帖成功」一起回滚。</p>
     */
    @Transactional
    public CommunityDtos.PostCreateResp publish(Long patientId, CommunityDtos.PostCreateReq req) {
        Post post = new Post();
        post.setPatientId(patientId);
        post.setTitle(req.title().trim());
        post.setContent(req.content().trim());
        post.setTopic(normalizeTopic(req.topic()));
        post.setImages(writeImages(req.images()));   // 内部已做来源与数量校验
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setViewCount(0);
        post.setHotScore(BigDecimal.ZERO);
        // 关键：先以 PENDING 落库，任何审核异常都不会导致内容丢失
        post.setStatus(STATUS_PENDING);
        postMapper.insert(post);

        // 审核走异步：接口只负责落库 + 投事件，耗时与审核模型无关。
        // 事件在事务提交后（AFTER_COMMIT）才被消费，避免审核线程读到一条后滚的帖子。
        eventPublisher.publishEvent(new PostSubmittedEvent(post.getId(), patientId));

        return new CommunityDtos.PostCreateResp(post.getId(), STATUS_PENDING, "内容已提交，审核中");
    }

    /**
     * 审核一条 PENDING 帖子并回写结论。
     *
     * <p>由 {@link PostAuditListener}（正常路径）与 {@link ModerationSweeper}（补偿路径）
     * 调用，因此<b>必须幂等</b>：进方法先校验状态，非 PENDING 直接返回。</p>
     */
    public void auditPendingPost(Long postId) {
        long startedAt = System.nanoTime();
        Post post = postMapper.selectById(postId);
        if (post == null || !STATUS_PENDING.equals(post.getStatus())) {
            return;
        }

        ContentModerationService.ModerationResult result =
                moderationService.moderate(post.getTitle(), post.getContent());
        String reason = truncate(result.reason(), AUDIT_REASON_MAX_LENGTH);

        Post patch = new Post();
        patch.setId(post.getId());
        patch.setStatus(result.action());
        patch.setAuditScore(BigDecimal.valueOf(result.score()).setScale(2, RoundingMode.HALF_UP));
        patch.setAuditReason(reason);
        patch.setAuditSource(AUDIT_SOURCE_AI);
        patch.setHotScore(computeHotScore(0, 0, 0, post.getCreatedAt()));

        // 条件更新：只有仍是 PENDING 才改，避免并发重复审核把已人工处理的结果覆盖掉
        int updated = postMapper.update(patch, new LambdaQueryWrapper<Post>()
                .eq(Post::getId, post.getId())
                .eq(Post::getStatus, STATUS_PENDING));
        if (updated == 0) {
            log.debug("帖子已被其他路径审核，跳过 postId={}", postId);
            return;
        }

        log.info("帖子审核完成 postId={}, status={}, score={}, source={}, auditCostMs={}",
                post.getId(), result.action(), result.score(), result.source(),
                (System.nanoTime() - startedAt) / 1_000_000);

        if (result.published()) {
            awardPostPointsAfterCommit(post.getPatientId(), post.getId());
        }
    }

    /**
     * 患者端帖子列表（仅 PUBLISHED）。
     *
     * @param sort     latest（默认，按发布时间倒序）或 hot（按热度分倒序）
     * @param topic    话题过滤，可为空
     * @param viewerId 当前患者 ID，用于填充 liked
     */
    public PageResult<CommunityDtos.PostVO> list(long page, long size, String topic, String sort, Long viewerId) {
        LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<Post>()
                .eq(Post::getStatus, STATUS_PUBLISHED);
        if (StringUtils.hasText(topic)) {
            wrapper.eq(Post::getTopic, topic.trim());
        }
        if ("hot".equalsIgnoreCase(sort)) {
            wrapper.orderByDesc(Post::getHotScore).orderByDesc(Post::getCreatedAt);
        } else {
            wrapper.orderByDesc(Post::getCreatedAt);
        }

        Page<Post> result = postMapper.selectPage(newPage(page, size), wrapper);
        List<Post> records = result.getRecords();
        Map<Long, CommunityDtos.AuthorVO> authors = loadAuthorsByIds(
                records.stream().map(Post::getPatientId).toList());
        Set<Long> likedPostIds = loadLikedPostIds(viewerId, records.stream().map(Post::getId).toList());
        return PageResult.of(result, post -> toPostVO(post, authors.get(post.getPatientId()),
                likedPostIds.contains(post.getId())));
    }

    /**
     * 帖子详情：浏览量 +1 后返回。
     *
     * <p>非 PUBLISHED 的帖子仅作者本人可见（便于作者查看「审核中」的帖子），
     * 其他患者一律 404，避免把待审/被拒内容泄漏出去。</p>
     */
    public CommunityDtos.PostVO detail(Long postId, Long viewerId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw BizException.notFound("帖子");
        }
        boolean owner = viewerId != null && viewerId.equals(post.getPatientId());
        if (!STATUS_PUBLISHED.equals(post.getStatus()) && !owner) {
            throw BizException.notFound("帖子");
        }
        // 原子自增：多人同时刷详情也不会丢计数
        postMapper.incrementViewCount(postId);
        post.setViewCount(nullSafe(post.getViewCount()) + 1);
        boolean liked = viewerId != null && postLikeMapper.selectCount(new LambdaQueryWrapper<PostLike>()
                .eq(PostLike::getPostId, postId)
                .eq(PostLike::getPatientId, viewerId)) > 0;
        return toPostVO(post, loadAuthor(post.getPatientId()), liked);
    }

    // ==================================================================
    // 患者端：点赞
    // ==================================================================

    /**
     * 点赞（幂等）。
     *
     * <p>「先查后插」在并发下存在窗口，因此额外依赖 {@code uk_post_like} 唯一索引：
     * 两次请求同时通过查询时，第二次 insert 会抛 {@link DuplicateKeyException}，
     * 这里捕获后按「已点赞」返回，用户侧不会看到 500。</p>
     */
    @Transactional
    public CommunityDtos.LikeVO like(Long postId, Long patientId) {
        Post post = postMapper.selectById(postId);
        if (post == null || !STATUS_PUBLISHED.equals(post.getStatus())) {
            throw BizException.notFound("帖子");
        }
        PostLike existing = postLikeMapper.selectOne(new LambdaQueryWrapper<PostLike>()
                .eq(PostLike::getPostId, postId)
                .eq(PostLike::getPatientId, patientId));
        if (existing != null) {
            return new CommunityDtos.LikeVO(true, nullSafe(post.getLikeCount()));
        }

        PostLike like = new PostLike();
        like.setPostId(postId);
        like.setPatientId(patientId);
        like.setCreatedAt(LocalDateTime.now());
        try {
            postLikeMapper.insert(like);
        } catch (DuplicateKeyException ex) {
            // 并发双击：唯一索引兜底，事务继续可用（H2/MySQL 只回滚该条语句）
            log.debug("重复点赞被唯一索引拦截 postId={}, patientId={}", postId, patientId);
            return new CommunityDtos.LikeVO(true, currentLikeCount(postId));
        }

        postMapper.incrementLikeCount(postId);
        Post latest = postMapper.selectById(postId);
        applyHotScore(latest);
        return new CommunityDtos.LikeVO(true, latest == null ? 0 : nullSafe(latest.getLikeCount()));
    }

    // ==================================================================
    // 患者端：评论
    // ==================================================================

    /** 评论列表：按时间正序，一级评论与回复平铺返回（parentId 供前端组装树）。 */
    public PageResult<CommunityDtos.CommentVO> listComments(Long postId, long page, long size) {
        requirePublished(postId);
        Page<Comment> result = commentMapper.selectPage(newPage(page, size), new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postId)
                .eq(Comment::getStatus, STATUS_PUBLISHED)
                .orderByAsc(Comment::getCreatedAt)
                .orderByAsc(Comment::getId));
        Map<Long, CommunityDtos.AuthorVO> authors = loadAuthorsByIds(
                result.getRecords().stream().map(Comment::getPatientId).toList());
        return PageResult.of(result, comment -> toCommentVO(comment, authors.get(comment.getPatientId())));
    }

    /**
     * 新增评论。
     *
     * <p>只有 PUBLISHED 的帖子可评论：待审/被拒内容不应产生新的互动，
     * 否则审核拒绝后还要连带清理评论。评论先过一遍本地规则（不过模型），
     * 挡住「加微信」这类高频导流。</p>
     */
    @Transactional
    public CommunityDtos.CommentVO createComment(Long postId, Long patientId,
                                                 CommunityDtos.CommentCreateReq req) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw BizException.notFound("帖子");
        }
        if (!STATUS_PUBLISHED.equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "帖子当前不可评论");
        }
        if (moderationService.hasBlockingViolation(req.content())) {
            throw new BizException(ErrorCode.CONFLICT, "评论包含违规内容，请修改后再试");
        }

        long parentId = req.parentId() == null ? 0L : req.parentId();
        if (parentId > 0) {
            Comment parent = commentMapper.selectById(parentId);
            if (parent == null || !postId.equals(parent.getPostId())) {
                throw new BizException(ErrorCode.BAD_REQUEST, "被回复的评论不存在");
            }
        }

        Comment comment = new Comment();
        comment.setPostId(postId);
        comment.setPatientId(patientId);
        comment.setParentId(parentId);
        comment.setContent(req.content().trim());
        comment.setLikeCount(0);
        comment.setStatus(STATUS_PUBLISHED);
        commentMapper.insert(comment);

        postMapper.incrementCommentCount(postId);
        applyHotScore(postMapper.selectById(postId));

        return toCommentVO(comment, loadAuthor(patientId));
    }

    // ==================================================================
    // 话题
    // ==================================================================

    /** 话题聚合。countByTopic 返回的是列名大小写不确定的 Map，这里做大小写不敏感读取。 */
    public List<CommunityDtos.TopicVO> topics() {
        return postMapper.countByTopic().stream()
                .map(row -> new CommunityDtos.TopicVO(stringValue(row, "topic"), longValue(row, "cnt")))
                .filter(topic -> StringUtils.hasText(topic.name()))
                .toList();
    }

    // ==================================================================
    // 运营端
    // ==================================================================

    /** 运营端帖子列表：默认全状态，可按 status / keyword（标题或正文）过滤，含 PENDING。 */
    public PageResult<CommunityDtos.PostVO> listForAdmin(long page, long size, String status, String keyword) {
        LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            wrapper.eq(Post::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(inner -> inner.like(Post::getTitle, kw).or().like(Post::getContent, kw));
        }
        wrapper.orderByDesc(Post::getCreatedAt).orderByDesc(Post::getId);

        Page<Post> result = postMapper.selectPage(newPage(page, size), wrapper);
        Map<Long, CommunityDtos.AuthorVO> authors = loadAuthorsByIds(
                result.getRecords().stream().map(Post::getPatientId).toList());
        return PageResult.of(result, post -> toPostVO(post, authors.get(post.getPatientId()), false));
    }

    /**
     * 人工审核：APPROVE -> PUBLISHED，REJECT -> REJECTED。
     *
     * <p>审核结论记为 MANUAL 并写审计日志（谁、何时、改了什么），
     * 满足医疗健康类内容「可追溯」的合规要求。通过时补发发帖积分，
     * 但因为 bizId 是 {@code post:{id}}，重复点「通过」不会重复发分。</p>
     */
    @Transactional
    public CommunityDtos.PostVO audit(Long postId, CommunityDtos.AuditReq req) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw BizException.notFound("帖子");
        }
        boolean approve = "APPROVE".equalsIgnoreCase(req.action());
        String reason = StringUtils.hasText(req.reason())
                ? req.reason().trim()
                : (approve ? "人工审核通过" : "人工审核拒绝");

        Post patch = new Post();
        patch.setId(postId);
        patch.setStatus(approve ? STATUS_PUBLISHED : STATUS_REJECTED);
        patch.setAuditReason(truncate(reason, AUDIT_REASON_MAX_LENGTH));
        patch.setAuditSource(AUDIT_SOURCE_MANUAL);
        postMapper.updateById(patch);

        auditLogService.record("POST_AUDIT", "post:" + postId,
                "action=" + req.action() + ", from=" + post.getStatus() + ", reason=" + reason);
        log.info("运营审核帖子 postId={}, action={}, from={}", postId, req.action(), post.getStatus());

        if (approve) {
            awardPostPointsAfterCommit(post.getPatientId(), postId);
        }
        Post latest = postMapper.selectById(postId);
        if (latest == null) {
            // 极端并发：审核期间被其他运营删除
            throw BizException.notFound("帖子");
        }
        return toPostVO(latest, loadAuthor(latest.getPatientId()), false);
    }

    /**
     * 逻辑删除帖子（@TableLogic），并写审计日志。
     *
     * <p>只删帖子本身：评论、点赞作为历史互动保留，避免误删後无法追溯；
     * 帖子查询都会被 {@code deleted = 0} 过滤掉，用户侧等价于消失。</p>
     */
    public void delete(Long postId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw BizException.notFound("帖子");
        }
        postMapper.deleteById(postId);
        auditLogService.record("POST_DELETE", "post:" + postId,
                "title=" + post.getTitle() + ", status=" + post.getStatus());
        log.info("运营删除帖子 postId={}", postId);
    }

    // ==================================================================
    // 热度 / 积分 / 可见性等内部方法
    // ==================================================================

    /**
     * 热度分：{@code (like*3 + comment*5 + view*0.1) / (1 + 发布小时数/24)}。
     *
     * <p>时间衰减让「老帖」自然沉底，新帖有机会冒头，避免热榜被历史爆款长期占据。
     * 结果保留 2 位小数，与 {@code post.hot_score DECIMAL(10,2)} 对齐。</p>
     */
    static BigDecimal computeHotScore(Integer likeCount, Integer commentCount, Integer viewCount,
                                      LocalDateTime createdAt) {
        BigDecimal raw = LIKE_WEIGHT.multiply(BigDecimal.valueOf(nullSafe(likeCount)))
                .add(COMMENT_WEIGHT.multiply(BigDecimal.valueOf(nullSafe(commentCount))))
                .add(VIEW_WEIGHT.multiply(BigDecimal.valueOf(nullSafe(viewCount))));
        double hours = 0.0;
        if (createdAt != null) {
            long minutes = Duration.between(createdAt, LocalDateTime.now()).toMinutes();
            hours = Math.max(0L, minutes) / 60.0;
        }
        BigDecimal decay = BigDecimal.valueOf(1.0 + hours / 24.0);
        return raw.divide(decay, 2, RoundingMode.HALF_UP);
    }

    /** 用最新的计数重算热度分。注意只更新 hot_score，不动 updated_at（热度变化不是内容编辑）。 */
    private void applyHotScore(Post post) {
        if (post == null) {
            return;
        }
        BigDecimal hot = computeHotScore(post.getLikeCount(), post.getCommentCount(),
                post.getViewCount(), post.getCreatedAt());
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, post.getId())
                .set(Post::getHotScore, hot));
    }

    /** 发帖积分：等帖子事务提交后再发，积分失败不影响发帖。 */
    private void awardPostPointsAfterCommit(Long patientId, Long postId) {
        if (patientId == null || postId == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            doAwardPostPoints(patientId, postId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                doAwardPostPoints(patientId, postId);
            }
        });
    }

    private void doAwardPostPoints(Long patientId, Long postId) {
        try {
            pointsService.award(patientId, PointsService.EVENT_POST_CREATED, "post:" + postId,
                    PointsService.POINTS_POST_CREATED, "发布帖子通过审核");
        } catch (Exception ex) {
            // 积分是激励，不是发帖的必要条件：失败只记日志，不回滚主流程
            log.warn("发帖积分发放失败 patientId={}, postId={}: {}", patientId, postId, ex.getMessage());
        }
    }

    private void requirePublished(Long postId) {
        Post post = postMapper.selectById(postId);
        if (post == null || !STATUS_PUBLISHED.equals(post.getStatus())) {
            throw BizException.notFound("帖子");
        }
    }

    private int currentLikeCount(Long postId) {
        Post post = postMapper.selectById(postId);
        return post == null ? 0 : nullSafe(post.getLikeCount());
    }

    // ==================================================================
    // 实体 -> VO 映射
    // ==================================================================

    private CommunityDtos.PostVO toPostVO(Post post, CommunityDtos.AuthorVO author, boolean liked) {
        return new CommunityDtos.PostVO(
                post.getId(),
                post.getTitle(),
                post.getContent(),
                post.getTopic(),
                readImages(post.getImages()),
                nullSafe(post.getLikeCount()),
                nullSafe(post.getCommentCount()),
                nullSafe(post.getViewCount()),
                liked,
                post.getStatus(),
                post.getAuditScore(),
                post.getAuditReason(),
                author == null ? new CommunityDtos.AuthorVO(post.getPatientId(), "已注销用户", null) : author,
                post.getCreatedAt());
    }

    private CommunityDtos.CommentVO toCommentVO(Comment comment, CommunityDtos.AuthorVO author) {
        return new CommunityDtos.CommentVO(
                comment.getId(),
                comment.getPostId(),
                comment.getParentId(),
                comment.getContent(),
                nullSafe(comment.getLikeCount()),
                comment.getStatus(),
                author == null
                        ? new CommunityDtos.AuthorVO(comment.getPatientId(), "已注销用户", null)
                        : author,
                comment.getCreatedAt());
    }

    /** 批量加载作者，避免帖子列表的 N+1 查询。 */
    private Map<Long, CommunityDtos.AuthorVO> loadAuthorsByIds(Collection<Long> patientIds) {
        if (patientIds == null || patientIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> distinctIds = patientIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        List<Patient> patients = patientMapper.selectBatchIds(distinctIds);
        Map<Long, CommunityDtos.AuthorVO> authors = new HashMap<>(patients.size() * 2);
        for (Patient patient : patients) {
            authors.put(patient.getId(),
                    new CommunityDtos.AuthorVO(patient.getId(), patient.getNickname(), patient.getAvatar()));
        }
        return authors;
    }

    private CommunityDtos.AuthorVO loadAuthor(Long patientId) {
        if (patientId == null) {
            return null;
        }
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            return new CommunityDtos.AuthorVO(patientId, "已注销用户", null);
        }
        return new CommunityDtos.AuthorVO(patient.getId(), patient.getNickname(), patient.getAvatar());
    }

    /** 批量查询「当前患者点过哪些帖子」，一次 IN 查询替代逐条判断。 */
    private Set<Long> loadLikedPostIds(Long viewerId, List<Long> postIds) {
        if (viewerId == null || postIds == null || postIds.isEmpty()) {
            return Set.of();
        }
        return postLikeMapper.selectList(new LambdaQueryWrapper<PostLike>()
                        .eq(PostLike::getPatientId, viewerId)
                        .in(PostLike::getPostId, postIds))
                .stream()
                .map(PostLike::getPostId)
                .collect(Collectors.toSet());
    }

    // ==================================================================
    // JSON / 分页 / 类型转换等工具方法
    // ==================================================================

    /** {@code post.images} 存 JSON 数组字符串，读取失败不应该让整个列表 500。 */
    private List<String> readImages(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception ex) {
            log.warn("解析帖子图片 JSON 失败，按空列表处理: {}", ex.getMessage());
            return List.of();
        }
    }

    private String writeImages(List<String> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        // 只接受本服务上传接口产出的地址。
        // 不校验的话，用户可以把任意外链塞进帖子——轻则盗链、重则把第三方追踪像素
        // 塞给所有浏览者，甚至借图片地址做 SSRF 探测。
        for (String image : images) {
            if (image == null || !image.startsWith(FILE_PREFIX)) {
                throw new BizException(ErrorCode.BAD_REQUEST);
            }
        }
        List<String> cleaned = images.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .toList();
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.size() > MAX_IMAGES) {
            throw new BizException(ErrorCode.BAD_REQUEST);
        }
        try {
            return objectMapper.writeValueAsString(cleaned);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.BAD_REQUEST, "图片列表格式不合法");
        }
    }

    private String normalizeTopic(String topic) {
        if (!StringUtils.hasText(topic)) {
            return null;
        }
        String cleaned = topic.trim();
        while (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned.isBlank() ? null : cleaned;
    }

    /** 分页参数兜底：page 至少 1，size 默认 10 且硬上限 100（防止一次拉全表）。 */
    private static <T> Page<T> newPage(long page, long size) {
        long safePage = page < 1 ? 1 : page;
        long safeSize = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        return new Page<>(safePage, safeSize);
    }

    private static int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }

    private static String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    /** countByTopic 返回的 Map，列名在 H2 下可能是 TOPIC/CNT，做大小写不敏感读取。 */
    @SuppressWarnings("unchecked")
    private static <T> T mapValue(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
        Object direct = row.get(key);
        if (direct != null) {
            return (T) direct;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (key.equalsIgnoreCase(entry.getKey())) {
                return (T) entry.getValue();
            }
        }
        return null;
    }

    private static String stringValue(Map<String, Object> row, String key) {
        Object value = mapValue(row, key);
        return value == null ? null : String.valueOf(value);
    }

    private static long longValue(Map<String, Object> row, String key) {
        Object value = mapValue(row, key);
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
