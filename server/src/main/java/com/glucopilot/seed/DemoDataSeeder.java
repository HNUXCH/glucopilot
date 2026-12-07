package com.glucopilot.seed;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.mapper.AiConversationMapper;
import com.glucopilot.ai.mapper.AiMessageMapper;
import com.glucopilot.alert.entity.HealthAlert;
import com.glucopilot.alert.entity.Reminder;
import com.glucopilot.alert.mapper.AlertMapper;
import com.glucopilot.alert.mapper.ReminderMapper;
import com.glucopilot.auth.entity.SysAdmin;
import com.glucopilot.auth.mapper.SysAdminMapper;
import com.glucopilot.community.entity.Comment;
import com.glucopilot.community.entity.Post;
import com.glucopilot.community.entity.PostLike;
import com.glucopilot.community.mapper.CommentMapper;
import com.glucopilot.community.mapper.PostLikeMapper;
import com.glucopilot.community.mapper.PostMapper;
import com.glucopilot.device.entity.Device;
import com.glucopilot.device.entity.DeviceBindLog;
import com.glucopilot.device.mapper.DeviceBindLogMapper;
import com.glucopilot.device.mapper.DeviceMapper;
import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import com.glucopilot.reward.entity.ExchangeOrder;
import com.glucopilot.reward.entity.MallItem;
import com.glucopilot.reward.entity.PointsRecord;
import com.glucopilot.reward.mapper.ExchangeOrderMapper;
import com.glucopilot.reward.mapper.MallItemMapper;
import com.glucopilot.reward.mapper.PointsRecordMapper;
import com.glucopilot.system.entity.AppConfig;
import com.glucopilot.system.mapper.AppConfigMapper;
import com.glucopilot.system.service.AppConfigService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 演示数据初始化。
 *
 * <p>首次启动时（patient 表为空）灌入一套可直接演示的数据：
 * 3 个运营账号、13 名患者、16 台血糖仪、近 90 天约 4700 条血糖记录、
 * 社区帖子、积分商城、AI 会话与健康预警。</p>
 *
 * <p>数据规模刻意控制在秒级初始化，便于面试官 clone 后一键启动就有效果。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements ApplicationRunner {

    private static final int DAYS = 90;

    private static final String[][] PATIENT_SEEDS = {
            {"demo-patient-1", "糖糖不甜", "2", "T2", "0", "1988", "168.0", "62.0"},
            {"demo-patient-2", "控糖老兵", "1", "T2", "1", "1965", "172.0", "74.0"},
            {"demo-patient-3", "早安小麦", "2", "GDM", "0", "1994", "160.0", "58.0"},
            {"demo-patient-4", "一只糖罐子", "2", "T1", "2", "2001", "165.0", "52.0"},
            {"demo-patient-5", "慢慢来就好", "1", "T2", "1", "1972", "175.0", "81.0"},
            {"demo-patient-6", "低GI生活家", "2", "PREDIABETES", "0", "1991", "163.0", "55.0"},
            {"demo-patient-7", "夜班护士小周", "2", "T2", "1", "1985", "158.0", "60.0"},
            {"demo-patient-8", "跑步的胖子", "1", "T2", "0", "1990", "178.0", "88.0"},
            {"demo-patient-9", "胰岛素小课堂", "2", "T1", "1", "1998", "162.0", "50.0"},
            {"demo-patient-10", "爷爷的血糖本", "1", "T2", "2", "1950", "170.0", "68.0"},
            {"demo-patient-11", "甜食戒断中", "2", "T2", "1", "1993", "166.0", "64.0"},
            {"demo-patient-12", "每天走一万步", "1", "PREDIABETES", "0", "1979", "173.0", "72.0"},
            {"demo-patient-13", "新确诊的小白", "2", "T2", "2", "2000", "161.0", "56.0"},
    };

    private static final String[] TOPICS = {"饮食", "运动", "用药", "情绪", "经验分享", "新手指南"};

    private final SysAdminMapper adminMapper;
    private final PatientMapper patientMapper;
    private final DeviceMapper deviceMapper;
    private final DeviceBindLogMapper bindLogMapper;
    private final GlucoseReadingMapper readingMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final PostLikeMapper postLikeMapper;
    private final MallItemMapper mallItemMapper;
    private final ExchangeOrderMapper orderMapper;
    private final PointsRecordMapper pointsRecordMapper;
    private final AlertMapper alertMapper;
    private final ReminderMapper reminderMapper;
    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final AppConfigMapper appConfigMapper;
    private final AppConfigService appConfigService;
    private final PasswordEncoder passwordEncoder;

    public DemoDataSeeder(SysAdminMapper adminMapper,
                          PatientMapper patientMapper,
                          DeviceMapper deviceMapper,
                          DeviceBindLogMapper bindLogMapper,
                          GlucoseReadingMapper readingMapper,
                          PostMapper postMapper,
                          CommentMapper commentMapper,
                          PostLikeMapper postLikeMapper,
                          MallItemMapper mallItemMapper,
                          ExchangeOrderMapper orderMapper,
                          PointsRecordMapper pointsRecordMapper,
                          AlertMapper alertMapper,
                          ReminderMapper reminderMapper,
                          AiConversationMapper conversationMapper,
                          AiMessageMapper messageMapper,
                          AppConfigMapper appConfigMapper,
                          AppConfigService appConfigService,
                          PasswordEncoder passwordEncoder) {
        this.adminMapper = adminMapper;
        this.patientMapper = patientMapper;
        this.deviceMapper = deviceMapper;
        this.bindLogMapper = bindLogMapper;
        this.readingMapper = readingMapper;
        this.postMapper = postMapper;
        this.commentMapper = commentMapper;
        this.postLikeMapper = postLikeMapper;
        this.mallItemMapper = mallItemMapper;
        this.orderMapper = orderMapper;
        this.pointsRecordMapper = pointsRecordMapper;
        this.alertMapper = alertMapper;
        this.reminderMapper = reminderMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.appConfigMapper = appConfigMapper;
        this.appConfigService = appConfigService;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) {
        Long existing = patientMapper.selectCount(null);
        if (existing != null && existing > 0) {
            log.info("检测到已有 {} 名患者，跳过演示数据初始化", existing);
            return;
        }
        long start = System.currentTimeMillis();
        log.info("开始初始化演示数据……");

        seedConfig();
        seedAdmins();
        List<Patient> patients = seedPatients();
        List<Device> devices = seedDevices(patients);
        seedReadings(patients, devices);
        seedPosts(patients);
        seedMall(patients);
        seedAlertsAndReminders(patients, devices);
        seedAiConversations(patients);

        appConfigService.load();
        log.info("演示数据初始化完成，耗时 {} ms", System.currentTimeMillis() - start);
    }

    // ---------------------------------------------------------------- 配置

    private void seedConfig() {
        putConfig("ai.enabled", "true", "AI 健康顾问总开关");
        putConfig("ai.daily-quota", "300", "单用户每日 AI 对话上限");
        putConfig("points.record-glucose", "5", "记录一次血糖奖励积分");
        putConfig("points.daily-checkin", "10", "每日首次打卡奖励积分");
        putConfig("points.post-created", "20", "发布一篇帖子奖励积分");
        putConfig("content.audit.auto-publish-threshold", "0.8", "AI 审核自动通过阈值");
        putConfig("alert.hypo-threshold", "3.9", "低血糖预警阈值 mmol/L");
        putConfig("alert.hyper-threshold", "13.9", "高血糖预警阈值 mmol/L");
    }

    private void putConfig(String key, String value, String desc) {
        AppConfig config = new AppConfig();
        config.setConfigKey(key);
        config.setConfigValue(value);
        config.setDescription(desc);
        config.setUpdatedAt(LocalDateTime.now());
        appConfigMapper.insert(config);
    }

    // ---------------------------------------------------------------- 运营账号

    private void seedAdmins() {
        createAdmin("admin", "admin123", "超级管理员", "SUPER_ADMIN", "13800000001");
        createAdmin("operator", "operator123", "运营专员", "OPERATOR", "13800000002");
        createAdmin("auditor", "auditor123", "内容审核员", "AUDITOR", "13800000003");
    }

    private void createAdmin(String username, String rawPassword, String realName, String role, String phone) {
        SysAdmin admin = new SysAdmin();
        admin.setUsername(username);
        admin.setPasswordHash(passwordEncoder.encode(rawPassword));
        admin.setRealName(realName);
        admin.setRole(role);
        admin.setPhone(phone);
        admin.setStatus(1);
        adminMapper.insert(admin);
    }

    // ---------------------------------------------------------------- 患者

    private List<Patient> seedPatients() {
        Random random = new Random(20250301L);
        List<Patient> patients = new ArrayList<>();
        for (int i = 0; i < PATIENT_SEEDS.length; i++) {
            String[] seed = PATIENT_SEEDS[i];
            Patient patient = new Patient();
            patient.setOpenId(seed[0]);
            patient.setNickname(seed[1]);
            patient.setGender(Integer.parseInt(seed[2]));
            patient.setDiabetesType(seed[3]);
            patient.setBirthYear(Integer.parseInt(seed[5]));
            patient.setHeightCm(new BigDecimal(seed[6]));
            patient.setWeightKg(new BigDecimal(seed[7]));
            patient.setPhone("139" + String.format("%08d", 10000000 + random.nextInt(89999999)));
            patient.setTargetLow(new BigDecimal("3.9"));
            patient.setTargetHigh(new BigDecimal("10.0"));
            patient.setPointsBalance(0);
            patient.setCity(List.of("杭州", "上海", "南京", "成都", "武汉", "北京").get(random.nextInt(6)));
            patient.setStatus("ACTIVE");
            patient.setLastActiveAt(LocalDateTime.now().minusHours(random.nextInt(72)));
            if (i > 0 && i % 6 == 0) {
                patient.setDiagnosedAt(LocalDate.now().minusYears(1 + random.nextInt(8)).minusDays(random.nextInt(300)));
            }
            patientMapper.insert(patient);
            patients.add(patient);
        }
        log.info("已创建 {} 名患者", patients.size());
        return patients;
    }

    // ---------------------------------------------------------------- 设备

    private List<Device> seedDevices(List<Patient> patients) {
        List<Device> devices = new ArrayList<>();
        Random random = new Random(777L);
        int total = 16;
        for (int i = 1; i <= total; i++) {
            Device device = new Device();
            device.setSn(String.format("GP-2025-%04d", i));
            device.setModel(i % 3 == 0 ? "GlucoPilot Pro" : "GlucoPilot A1");
            device.setFirmwareVersion(i % 3 == 0 ? "2.1.4" : "1.8.2");
            device.setBattery(60 + random.nextInt(41));
            device.setTotalUploads(0L);
            device.setStatus("UNBOUND");
            device.setManufactureDate(LocalDate.now().minusMonths(6).minusDays(random.nextInt(120)));
            device.setRemark("演示设备");
            deviceMapper.insert(device);
            devices.add(device);
        }

        // 前 13 台绑定给前 13 名患者（一用户一设备）
        for (int i = 0; i < patients.size(); i++) {
            Device device = devices.get(i);
            Patient patient = patients.get(i);
            device.setBoundPatientId(patient.getId());
            device.setStatus(i == 10 ? "OFFLINE" : (i == 11 ? "FAULT" : "ONLINE"));
            device.setActivatedAt(LocalDateTime.now().minusDays(DAYS - i));
            device.setLastHeartbeatAt("ONLINE".equals(device.getStatus())
                    ? LocalDateTime.now().minusMinutes(random.nextInt(10))
                    : LocalDateTime.now().minusDays(2 + random.nextInt(5)));
            deviceMapper.updateById(device);

            DeviceBindLog log = new DeviceBindLog();
            log.setDeviceId(device.getId());
            log.setPatientId(patient.getId());
            log.setAction("BIND");
            log.setOperator("patient:" + patient.getId());
            log.setCreatedAt(LocalDateTime.now().minusDays(DAYS - i));
            bindLogMapper.insert(log);
        }
        log.info("已创建 {} 台设备并完成绑定", devices.size());
        return devices;
    }

    // ---------------------------------------------------------------- 血糖

    private void seedReadings(List<Patient> patients, List<Device> devices) {
        LocalDate today = LocalDate.now();
        long total = 0;
        for (int i = 0; i < patients.size(); i++) {
            Patient patient = patients.get(i);
            int control = i % 3 == 0 ? 0 : (i % 3 == 1 ? 1 : 2);
            double hypoRate = i % 4 == 0 ? 0.035 : 0.008;
            List<GlucoseSeriesGenerator.Reading> series =
                    GlucoseSeriesGenerator.generate(1000L + i, control, hypoRate, DAYS, today);

            Device device = devices.get(i);
            List<GlucoseReading> batch = new ArrayList<>(200);
            for (GlucoseSeriesGenerator.Reading r : series) {
                GlucoseReading reading = new GlucoseReading();
                reading.setPatientId(patient.getId());
                reading.setDeviceId(device.getId());
                reading.setValue(r.value());
                reading.setMeasuredAt(r.measuredAt());
                reading.setPeriod(r.period());
                reading.setSource("DEVICE");
                reading.setLevel(levelOf(r.value()));
                reading.setCreatedAt(r.measuredAt());
                batch.add(reading);
                if (batch.size() >= 200) {
                    readingMapper.insertBatch(batch);
                    total += batch.size();
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                readingMapper.insertBatch(batch);
                total += batch.size();
            }
            device.setTotalUploads((long) series.size());
            deviceMapper.updateById(device);
        }
        log.info("已生成 {} 条血糖记录", total);
    }

    private String levelOf(BigDecimal value) {
        double v = value.doubleValue();
        if (v < 3.9) {
            return "LOW";
        }
        if (v <= 10.0) {
            return "IN_RANGE";
        }
        return v <= 13.9 ? "HIGH" : "VERY_HIGH";
    }

    // ---------------------------------------------------------------- 社区

    private static final String[][] POST_SEEDS = {
            {"确诊两年，我的空腹血糖从 9.2 降到 6.1", "刚确诊那会儿空腹 9.2，医生说再不管就要打胰岛素了。这两年我做了三件事：第一，主食换成杂粮饭，白米饭只在中午吃小半碗；第二，每天晚饭后快走 40 分钟，雷打不动；第三，买了一台血糖仪，坚持记录。现在空腹稳定在 5.8~6.3，糖化 6.2。想说的就是：别怕，慢慢来。", "经验分享"},
            {"早餐吃什么血糖不飙？分享我的 7 天搭配", "踩了无数坑之后总结的：燕麦+水煮蛋+无糖豆浆是最稳的，餐后基本不超过 8。全麦面包夹生菜也行。千万别喝粥，小米粥都能到 12。分享一下我这一周的早餐记录，供参考。", "饮食"},
            {"关于餐后运动，我的一点体会", "以前吃完饭就坐着，餐后两小时经常 11+。后来改成饭后 20 分钟开始散步，速度大概每小时 5 公里，坚持了一个月，餐后基本能压到 8.5 以内。关键是别剧烈运动，快走就够了。", "运动"},
            {"二甲双胍吃了一个月，胃肠道反应正常吗", "刚开始吃的时候拉肚子、没胃口，一天两三次。医生说随餐吃会好一些，试了确实缓解。想问问大家有没有类似经历，一般多久适应？", "用药"},
            {"新确诊，有点焦虑，怎么调整心态", "上个月体检发现空腹 8.1，复查糖化 7.8。这几天一直在网上查资料，越查越害怕，晚上睡不着。有没有前辈能聊聊，刚开始是怎么走出来的？", "情绪"},
            {"血糖仪怎么校准？我好像测不准", "同一滴血连测两次，一次 6.4 一次 7.1，差得有点多。是不是试纸过期了？还是需要校准？求教。", "新手指南"},
            {"记录血糖三个月，我的 TIR 从 58% 到 79%", "没有用药，纯靠饮食调整和运动。最大的改变是：每餐先吃蔬菜，再吃肉，最后吃主食。这个小习惯让我的餐后峰值平均降了 1.8。", "经验分享"},
            {"孕期糖尿病怎么吃才不影响宝宝", "24 周查出妊娠糖尿病，现在 28 周。营养科给的方案是少量多餐，一天六顿，主食定量。想问问同样经历的姐妹，产后能恢复吗？", "饮食"},
            {"低血糖的那次经历，现在想起来还后怕", "有天早上没吃早饭就出门，走到地铁站突然心慌、出冷汗、手抖。幸好包里有一块巧克力，吃完十分钟缓过来了。提醒大家：出门一定带糖。", "经验分享"},
            {"一型糖尿病用动态血糖仪值得吗", "一直在扎手指，一天五六次，指尖都起茧了。听说动态血糖仪可以连续监测，但价格不便宜。用过的朋友说说体验？", "用药"},
            {"给爸爸买了个血糖仪，他总忘记测", "老人家用电子产品不太熟练，提醒了他还嫌烦。有没有什么办法让他养成习惯？", "新手指南"},
            {"秋季血糖波动大，大家有同感吗", "天气一凉，同样的饮食，血糖就是比夏天高 0.5~1。查了下好像和活动量减少有关。", "经验分享"},
            {"分享一个降糖小零食：烤鹰嘴豆", "嘴馋的时候抓一小把，GI 低还有饱腹感。做法也简单，泡一夜沥干，撒点盐烤 25 分钟。", "饮食"},
            {"关于喝汤，有个疑问", "我妈说饭前喝碗清汤可以少吃点，但又听说汤泡饭升糖快。到底哪个说法对？", "饮食"},
            {"运动之后血糖反而升高，正常吗", "每次跑步半小时，跑完测血糖反而比跑前高 1.5，这是为什么？", "运动"},
            {"糖化血红蛋白多久测一次比较合适", "已经三个月没测了，平时血糖控制得还行，需要按季度去测吗？", "新手指南"},
            {"给大家推荐一个记录血糖的小技巧", "我用手机拍照记录每一餐，然后在备注里写血糖值，复诊的时候给医生看，特别直观。", "经验分享"},
            {"胰岛素笔的保存温度，夏天怎么办", "出差在外没有冰箱，胰岛素笔怎么保存？", "用药"},
    };

    private void seedPosts(List<Patient> patients) {
        Random random = new Random(2024L);
        List<Post> posts = new ArrayList<>();
        for (int i = 0; i < POST_SEEDS.length; i++) {
            String[] seed = POST_SEEDS[i];
            Patient author = patients.get(i % patients.size());
            Post post = new Post();
            post.setPatientId(author.getId());
            post.setTitle(seed[0]);
            post.setContent(seed[1]);
            post.setTopic(seed[2]);
            post.setImages(null);
            post.setLikeCount(random.nextInt(40));
            post.setCommentCount(0);
            post.setViewCount(80 + random.nextInt(900));
            post.setStatus(i % 9 == 0 ? "PENDING" : "PUBLISHED");
            post.setAuditScore(i % 9 == 0 ? new BigDecimal("0.62") : new BigDecimal("0.95"));
            post.setAuditReason(i % 9 == 0 ? "内容涉及用药建议，建议人工复核" : null);
            post.setAuditSource("AI");
            LocalDateTime createdAt = LocalDateTime.now().minusDays(random.nextInt(45)).minusHours(random.nextInt(20));
            post.setCreatedAt(createdAt);
            post.setUpdatedAt(createdAt);
            post.setHotScore(BigDecimal.valueOf(post.getLikeCount() * 3.0 + post.getViewCount() * 0.1)
                    .setScale(2, RoundingMode.HALF_UP));
            postMapper.insert(post);
            posts.add(post);
        }

        String[] commentTexts = {
                "太有用了，感谢分享！", "我也是这么做的，确实有效。", "请问杂粮饭具体是哪几种米？",
                "收藏了，回去试试。", "楼主好有毅力，我坚持不下来。", "医生也这么建议我的。",
                "请问运动是饭后马上开始吗？", "加油，一起控糖！"
        };
        for (int i = 0; i < posts.size(); i++) {
            Post post = posts.get(i);
            int count = random.nextInt(4);
            for (int c = 0; c < count; c++) {
                Comment comment = new Comment();
                comment.setPostId(post.getId());
                comment.setPatientId(patients.get((i + c + 1) % patients.size()).getId());
                comment.setParentId(0L);
                comment.setContent(commentTexts[random.nextInt(commentTexts.length)]);
                comment.setLikeCount(random.nextInt(8));
                comment.setStatus("PUBLISHED");
                comment.setCreatedAt(post.getCreatedAt().plusHours(1 + c * 3));
                commentMapper.insert(comment);
            }
            post.setCommentCount(count);
            postMapper.updateById(post);
        }

        // 点赞关系
        for (int i = 0; i < 60; i++) {
            Post post = posts.get(random.nextInt(posts.size()));
            Patient patient = patients.get(random.nextInt(patients.size()));
            Long exists = postLikeMapper.selectCount(new LambdaQueryWrapper<PostLike>()
                    .eq(PostLike::getPostId, post.getId())
                    .eq(PostLike::getPatientId, patient.getId()));
            if (exists != null && exists > 0) {
                continue;
            }
            PostLike like = new PostLike();
            like.setPostId(post.getId());
            like.setPatientId(patient.getId());
            like.setCreatedAt(LocalDateTime.now().minusHours(random.nextInt(200)));
            postLikeMapper.insert(like);
        }
        log.info("已创建 {} 篇帖子", posts.size());
    }

    // ---------------------------------------------------------------- 积分商城

    private void seedMall(List<Patient> patients) {
        Object[][] items = {
                {"血糖试纸 50 片装", "通用型试纸，适配 GlucoPilot A1", 500, 40, "耗材"},
                {"便携血糖仪收纳包", "防泼水材质，可放试纸与采血针", 320, 60, "配件"},
                {"无糖高纤饼干礼盒", "低 GI 配方，独立小包装", 260, 120, "食品"},
                {"医用级采血针 100 支", "32G 超细针头，痛感更低", 380, 80, "耗材"},
                {"定制控糖记录本", "含 90 天血糖记录表与饮食日记页", 180, 200, "周边"},
                {"运动手环（定制款）", "计步 + 心率 + 久坐提醒", 1800, 10, "数码"},
        };
        Random random = new Random(88L);
        for (Object[] row : items) {
            MallItem item = new MallItem();
            item.setName((String) row[0]);
            item.setDescription((String) row[1]);
            item.setPointsCost((Integer) row[2]);
            item.setStock((Integer) row[3]);
            item.setExchanged(random.nextInt(30));
            item.setCategory((String) row[4]);
            item.setStatus(1);
            mallItemMapper.insert(item);
        }

        // 给患者发一些积分并留下流水
        int[] initialPoints = {1280, 860, 640, 1520, 420, 980, 300, 760, 1120, 540, 880, 240, 460};
        for (int i = 0; i < patients.size(); i++) {
            Patient patient = patients.get(i);
            int balance = 0;
            String[][] events = {
                    {"DAILY_CHECKIN", "每日打卡"},
                    {"RECORD_GLUCOSE", "记录血糖"},
                    {"POST_CREATED", "发布帖子"},
                    {"RECORD_GLUCOSE", "记录血糖"}
            };
            int target = initialPoints[i % initialPoints.length];
            int chunk = target / events.length;
            for (int e = 0; e < events.length; e++) {
                balance += chunk;
                PointsRecord record = new PointsRecord();
                record.setPatientId(patient.getId());
                record.setChangeAmount(chunk);
                record.setBalanceAfter(balance);
                record.setEventType(events[e][0]);
                record.setBizId("seed-" + patient.getId() + "-" + e);
                record.setRemark(events[e][1]);
                record.setCreatedAt(LocalDateTime.now().minusDays(20 - e * 3L));
                pointsRecordMapper.insert(record);
            }
            patient.setPointsBalance(balance);
            patientMapper.updateById(patient);
        }

        // 一笔已完成的兑换订单
        Patient buyer = patients.get(0);
        MallItem firstItem = mallItemMapper.selectList(null).get(0);
        ExchangeOrder order = new ExchangeOrder();
        order.setOrderNo("EX" + LocalDateTime.now().minusDays(3).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + "0001");
        order.setPatientId(buyer.getId());
        order.setItemId(firstItem.getId());
        order.setItemName(firstItem.getName());
        order.setPointsCost(firstItem.getPointsCost());
        order.setQuantity(1);
        order.setStatus("SHIPPED");
        order.setReceiver("糖糖");
        order.setPhone("13900000001");
        order.setAddress("浙江省杭州市西湖区文三路 100 号");
        orderMapper.insert(order);
    }

    // ---------------------------------------------------------------- 预警 / 提醒

    private void seedAlertsAndReminders(List<Patient> patients, List<Device> devices) {
        Random random = new Random(505L);
        String[][] alertTemplates = {
                {"HYPO", "HIGH", "检测到低血糖", "当前血糖 3.2 mmol/L，建议立即补充 15g 快速碳水，15 分钟后复测"},
                {"HYPER", "MEDIUM", "餐后血糖偏高", "餐后 2 小时血糖 13.6 mmol/L，建议调整主食结构并适度活动"},
                {"RAPID_DROP", "MEDIUM", "血糖下降过快", "4 小时内下降 3.1 mmol/L，请留意是否用药过量"},
        };
        for (int i = 0; i < 18; i++) {
            String[] tpl = alertTemplates[i % alertTemplates.length];
            HealthAlert alert = new HealthAlert();
            alert.setPatientId(patients.get(random.nextInt(patients.size())).getId());
            alert.setAlertType(tpl[0]);
            alert.setSeverity(tpl[1]);
            alert.setTitle(tpl[2]);
            alert.setMessage(tpl[3]);
            alert.setValue(BigDecimal.valueOf(2.9 + random.nextDouble() * 11).setScale(1, RoundingMode.HALF_UP));
            alert.setStatus(i < 4 ? "NEW" : (i < 8 ? "READ" : "HANDLED"));
            alert.setCreatedAt(LocalDateTime.now().minusHours(random.nextInt(300)));
            if (!"NEW".equals(alert.getStatus())) {
                alert.setHandledAt(alert.getCreatedAt().plusHours(2));
            }
            alertMapper.insert(alert);
        }

        String[][] reminderTemplates = {
                {"空腹血糖", "07:00"}, {"早餐后 2 小时", "09:30"},
                {"午餐后 2 小时", "13:30"}, {"晚餐后 2 小时", "19:30"}, {"睡前血糖", "22:00"}
        };
        for (Patient patient : patients) {
            int n = 1 + random.nextInt(3);
            for (int i = 0; i < n; i++) {
                String[] tpl = reminderTemplates[(patient.getId().intValue() + i) % reminderTemplates.length];
                Reminder reminder = new Reminder();
                reminder.setPatientId(patient.getId());
                reminder.setLabel(tpl[0]);
                reminder.setRemindTime(LocalTime.parse(tpl[1]));
                reminder.setWeekdays(i % 2 == 0 ? "1,2,3,4,5" : "1,2,3,4,5,6,7");
                reminder.setEnabled(i == 0 ? 1 : 0);
                reminder.setCreatedAt(LocalDateTime.now().minusDays(30));
                reminderMapper.insert(reminder);
            }
        }
    }

    // ---------------------------------------------------------------- AI 会话

    private static final String[][] SAMPLE_DIALOGUE = {
            {"user", "我最近空腹血糖一直在 7.8 左右，早餐应该怎么吃？"},
            {"assistant", "空腹 7.8 mmol/L 属于偏高，早餐的关键是控制总碳水量并提高蛋白质比例。\n\n"
                    + "**推荐搭配**：燕麦 40g + 水煮蛋 1 个 + 无糖豆浆 200ml，餐后血糖通常能控制在 8.5 以内。\n\n"
                    + "**要避开的**：白粥、馒头、米糊这类高 GI 主食，很容易把餐后血糖推到 11 以上。\n\n"
                    + "建议进餐顺序调整为「先吃蔬菜 → 再吃蛋白质 → 最后吃主食」，这个习惯能让餐后峰值平均降低 1~2 mmol/L。\n\n"
                    + "> 以上建议仅供日常参考，具体方案请结合主治医生的意见调整。"},
            {"user", "那我需要吃降糖药吗？"},
            {"assistant", "是否用药需要结合糖化血红蛋白、并发症情况和整体风险评估，这不是我能替你决定的。\n\n"
                    + "从你提供的数据看，空腹持续 7.8 已经超过一般控制目标（4.4~7.0），建议尽快复诊，"
                    + "并带上近两周的血糖记录给医生看。\n\n"
                    + "**就医前可以准备**：近 7 天空腹与餐后数据、近期体重变化、目前的饮食与运动习惯。\n\n"
                    + "> 任何药物方案都必须由医生制定，请不要自行购买或调整剂量。"}
    };

    private void seedAiConversations(List<Patient> patients) {
        Random random = new Random(66L);
        String[] intents = {"NUTRITION", "GLUCOSE_QUERY", "MEDICATION", "EXERCISE"};
        for (int i = 0; i < 6; i++) {
            Patient patient = patients.get(i % patients.size());
            AiConversation conversation = new AiConversation();
            conversation.setSessionId("s-seed" + String.format("%016d", i));
            conversation.setPatientId(patient.getId());
            conversation.setTitle(i % 2 == 0 ? "早餐怎么吃血糖不飙" : "关于用药的疑问");
            conversation.setMessageCount(SAMPLE_DIALOGUE.length);
            conversation.setTotalPromptTokens(820 + random.nextInt(400));
            conversation.setTotalCompletionTokens(430 + random.nextInt(300));
            conversation.setSummarizedUntil(0);
            conversation.setProvider("deepseek");
            conversation.setStatus("ACTIVE");
            conversation.setLastMessageAt(LocalDateTime.now().minusHours(random.nextInt(60)));
            conversationMapper.insert(conversation);

            int seq = 0;
            for (String[] d : SAMPLE_DIALOGUE) {
                seq++;
                AiMessage message = new AiMessage();
                message.setConversationId(conversation.getId());
                message.setSessionId(conversation.getSessionId());
                message.setSequenceNo(seq);
                message.setRole(d[0]);
                message.setContent(d[1]);
                message.setCreatedAt(conversation.getLastMessageAt().minusMinutes(5L - seq));
                if ("assistant".equals(d[0])) {
                    message.setIntent(intents[i % intents.length]);
                    message.setProvider("deepseek");
                    message.setModel("deepseek-chat");
                    message.setPromptTokens(180 + random.nextInt(60));
                    message.setCompletionTokens(150 + random.nextInt(80));
                    message.setLatencyMs(2200 + random.nextInt(1800));
                    message.setFirstTokenMs(600 + random.nextInt(500));
                    message.setFinishReason("stop");
                    message.setRetrievedChunks("[{\"docId\":\"kb-002\",\"title\":\"中国2型糖尿病膳食指南要点\",\"score\":0.86}]");
                    message.setToolCalls("[{\"name\":\"get_glucose_summary\",\"arguments\":{\"days\":7},\"latencyMs\":38}]");
                }
                message.setPromptTokens(message.getPromptTokens() == null ? 0 : message.getPromptTokens());
                message.setCompletionTokens(message.getCompletionTokens() == null ? 0 : message.getCompletionTokens());
                message.setLatencyMs(message.getLatencyMs() == null ? 0 : message.getLatencyMs());
                message.setFirstTokenMs(message.getFirstTokenMs() == null ? 0 : message.getFirstTokenMs());
                messageMapper.insert(message);
            }
        }
        log.info("已创建演示 AI 会话");
    }
}
