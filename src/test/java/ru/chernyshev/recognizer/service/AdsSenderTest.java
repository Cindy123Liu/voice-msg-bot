package ru.chernyshev.recognizer.service;

import com.google.common.collect.Streams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextTestExecutionListener;
import ru.chernyshev.recognizer.FixtureHelper;
import ru.chernyshev.recognizer.RepoFactory4Test;
import ru.chernyshev.recognizer.entity.AdsSended;
import ru.chernyshev.recognizer.entity.AdsEntity;
import ru.chernyshev.recognizer.entity.ChatEntity;
import ru.chernyshev.recognizer.model.AdsButton;
import ru.chernyshev.recognizer.model.AdsType;
import ru.chernyshev.recognizer.repository.AdsSendedRepository;
import ru.chernyshev.recognizer.repository.AdsRepository;
import ru.chernyshev.recognizer.repository.ChatRepository;

import org.springframework.lang.Nullable;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = {AdsSenderTest.AdsSenderTestTestContextConfiguration.class, RepoFactory4Test.class})
@AutoConfigureMockMvc
@TestExecutionListeners({DependencyInjectionTestExecutionListener.class,
        DirtiesContextTestExecutionListener.class})
public class AdsSenderTest {

    private static final Logger logger = LoggerFactory.getLogger(AdsSenderTest.class);

    @Autowired
    AdsSenderService adsSenderService;
    @Autowired
    AdsService adsService;
    @Autowired
    AdsRepository adsRepository;
    @Autowired
    AdsSendedRepository adsDirectRepository;
    @Autowired
    ChatRepository chatRepository;

    @Configuration
    @TestPropertySource("classpath:application.properties")
    static class AdsSenderTestTestContextConfiguration {

        @Value("${ads.batch.size}")
        private int batchSize;
        @Value("${ads.direct.max.count.per.second}")
        private int maxMessagePerSecond;

        @MockBean
        RecognizerBotService recognizerBotService;

        @Bean
        public AdsService adsService(AdsRepository adsRepository, AdsSendedRepository adsDirectRepository) {
            return new AdsService(adsRepository, adsDirectRepository);
        }

        @Bean
        public AdsSenderService adsSenderService(AdsSendedRepository adsDirectRepository, AdsService adsService, ChatRepository chatRepository) {
            return new AdsSenderService(recognizerBotService, adsService, chatRepository, batchSize, maxMessagePerSecond);
        }
    }

    @BeforeEach
    public void before() {
        logger.info("Before test start");
        chatRepository.deleteAll();
        adsRepository.deleteAll();
        adsDirectRepository.deleteAll();
        logger.info("db is clear");
    }

    @Test
    public void addTaskCheck() {
        AdsEntity s = createAdsTask(13L);
        adsRepository.save(s);

        adsService.checkTask();
        AdsButton current = adsService.getCurrent();
        assertNotNull(current);
    }

    @Test
    public void sendTaskCheck() {
        Iterable<AdsSended> wasSend = adsDirectRepository.findAll();
        assertFalse(wasSend.iterator().hasNext());

        AdsEntity ads = createAdsTask(13L);
        adsRepository.save(ads);

        List<ChatEntity> chats = generateChats(100, null);
        chatRepository.saveAll(chats);

        adsSenderService.checkNeedSend();
        wasSend = adsDirectRepository.findAll();

        Set<Long> sendToTelegramIds = new HashSet<>();
        Iterator<AdsSended> wasSendIterator = wasSend.iterator();
        for (int i = 0; i < ads.getMaxCount(); i++) {
            assertTrue(wasSendIterator.hasNext());
            AdsSended adsSend = wasSendIterator.next();
            assertFalse(sendToTelegramIds.contains(adsSend.getChatId()));
            sendToTelegramIds.add(adsSend.getChatId());
        }
        assertFalse(wasSendIterator.hasNext());
    }

    @Test
    public void notSendAdsTwice() {
        Iterable<AdsSended> wasSend = adsDirectRepository.findAll();
        assertFalse(wasSend.iterator().hasNext());

        AdsEntity ads = createAdsTask(13L);
        adsRepository.save(ads);

        List<ChatEntity> chats = generateChats(7, "private");
        chatRepository.saveAll(chats);

        assertTrue(ads.getMaxCount() > chats.size());

        adsSenderService.checkNeedSend();
        wasSend = adsDirectRepository.findAll();

        Iterator<AdsSended> wasSendIterator = wasSend.iterator();
        for (int i = 0; i < chats.size(); i++) {
            assertTrue(wasSendIterator.hasNext());
            wasSendIterator.next();
        }
        assertFalse(wasSendIterator.hasNext());
    }

    @Test
    public void notSendAdsTwiceFromCenter() {
        Iterable<AdsSended> wasSend = adsDirectRepository.findAll();
        assertFalse(wasSend.iterator().hasNext());

        AdsEntity ads = createAdsTask(13L);
        adsRepository.save(ads);

        List<ChatEntity> chats = generateChats(7, "private");
        chatRepository.saveAll(chats);

        AdsEntity completeAdsTask = createCompleteAdsTask();
        adsRepository.save(completeAdsTask);

        long completeTaskId = completeAdsTask.getId();
        adsDirectRepository.save(new AdsSended(completeTaskId, chats.get(0).getId(), true));
        adsDirectRepository.save(new AdsSended(completeTaskId, chats.get(1).getId(), true));

        assertTrue(ads.getMaxCount() > chats.size());

        adsSenderService.checkNeedSend();

        Iterable<AdsSended> allSend = adsDirectRepository.findAll();
        assertEquals(2, Streams.stream(allSend).filter(q -> q.getAdsId().equals(completeTaskId)).count());
        assertEquals(7, Streams.stream(allSend).filter(q -> q.getAdsId().equals(ads.getId())).count());

    }

//    @Test
    public void checkLimitRate() {
        AdsEntity ads = createAdsTask(120L);
        adsRepository.save(ads);

        List<ChatEntity> chats = generateChats(120, "private");
        chatRepository.saveAll(chats);

        LocalDateTime before = LocalDateTime.now();
        adsSenderService.checkNeedSend();
        long seconds = before.until(LocalDateTime.now(), ChronoUnit.SECONDS );
        logger.debug("test check limit rate: {}", seconds);
        assertTrue(seconds > 20);
    }

    private List<ChatEntity> generateChats(int count, @Nullable String groupType) {
        List<ChatEntity> chats = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            chats.add(FixtureHelper.createChat(i, groupType));
        }
        return chats;
    }

    private AdsEntity createAdsTask(Long maxCount) {
        return new AdsEntity(LocalDateTime.now().minusMinutes(1), LocalDateTime.now().plusMinutes(1), "ya.ru", "some", null, maxCount, AdsType.DIRECT);
    }

    private AdsEntity createCompleteAdsTask() {
        return new AdsEntity(LocalDateTime.now().minusMinutes(2), LocalDateTime.now().minusMinutes(1), "ya.ru", "some", null, 13L, AdsType.DIRECT);
    }
}
