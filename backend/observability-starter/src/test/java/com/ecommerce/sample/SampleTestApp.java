package com.ecommerce.sample;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = SampleTestApp.TestItem.class)
@EnableJpaRepositories(basePackageClasses = SampleTestApp.SampleRepository.class, considerNestedRepositories = true)
public class SampleTestApp {

    @Entity
    @Table(name = "test_items")
    public static class TestItem {
        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        private String name;

        protected TestItem() {
        }

        public TestItem(String name) {
            this.name = name;
        }

        public UUID getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public interface SampleRepository extends JpaRepository<TestItem, UUID> {
        @Query("select t from SampleTestApp$TestItem t")
        List<TestItem> findAllViaJpql();

        @Modifying
        @Query("update SampleTestApp$TestItem t set t.name = :name where t.id = :id")
        int updateNameById(@Param("id") UUID id, @Param("name") String name);

        @Query(value = "SELECT COUNT(*) FROM test_items", nativeQuery = true)
        long countNative();
    }

    @Service
    public static class InnerHelper {
        public void throwBoom() {
            throw new IllegalStateException("boom");
        }
    }

    @Service
    public static class SampleService {
        private final SampleRepository repository;
        private final InnerHelper innerHelper;
        private final EntityManager entityManager;

        public SampleService(SampleRepository repository, InnerHelper innerHelper, EntityManager entityManager) {
            this.repository = repository;
            this.innerHelper = innerHelper;
            this.entityManager = entityManager;
        }

        @Transactional
        public UUID createItem(String name) {
            return repository.save(new TestItem(name)).getId();
        }

        @Transactional
        public void updateAndDeleteExercise(UUID id) {
            repository.updateNameById(id, "updated-secret-value");
            repository.countNative();

            CriteriaBuilder cb = entityManager.getCriteriaBuilder();
            CriteriaQuery<TestItem> cq = cb.createQuery(TestItem.class);
            cq.select(cq.from(TestItem.class));
            entityManager.createQuery(cq).getResultList();

            repository.deleteById(id);
            repository.flush();
        }

        public int listCount() {
            return repository.findAllViaJpql().size();
        }

        public void failDeeply() {
            innerHelper.throwBoom();
        }
    }

    @RestController
    public static class SampleController {
        private final SampleService service;

        public SampleController(SampleService service) {
            this.service = service;
        }

        @PostMapping("/test/items")
        public UUID create(@RequestParam String name) {
            return service.createItem(name);
        }

        @GetMapping("/test/items")
        public int count() {
            return service.listCount();
        }
    }
}
