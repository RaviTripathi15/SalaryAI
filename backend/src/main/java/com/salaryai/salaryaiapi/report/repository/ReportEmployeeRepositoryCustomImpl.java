package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Organization-scoped criteria queries for employee reports. */
public class ReportEmployeeRepositoryCustomImpl implements ReportEmployeeRepositoryCustom {

    private static final char LIKE_ESCAPE = '\\';

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<Employee> findWithFilters(
            Long organizationId,
            String searchPattern,
            EmploymentStatus status,
            String department,
            boolean unknownDepartment,
            LocalDate fromDate,
            LocalDate toDate,
            Pageable pageable) {

        CriteriaBuilder builder = entityManager.getCriteriaBuilder();

        CriteriaQuery<Employee> query = builder.createQuery(Employee.class);
        Root<Employee> root = query.from(Employee.class);
        query.where(predicates(
                builder, root, organizationId, searchPattern, status, department,
                unknownDepartment, fromDate, toDate));
        applySort(builder, query, root, pageable);

        TypedQuery<Employee> typedQuery = entityManager.createQuery(query);
        typedQuery.setFirstResult((int) pageable.getOffset());
        typedQuery.setMaxResults(pageable.getPageSize());
        List<Employee> content = typedQuery.getResultList();

        CriteriaQuery<Long> countQuery = builder.createQuery(Long.class);
        Root<Employee> countRoot = countQuery.from(Employee.class);
        countQuery.select(builder.count(countRoot));
        countQuery.where(predicates(
                builder, countRoot, organizationId, searchPattern, status, department,
                unknownDepartment, fromDate, toDate));
        long total = entityManager.createQuery(countQuery).getSingleResult();

        return new PageImpl<>(content, pageable, total);
    }

    private Predicate[] predicates(
            CriteriaBuilder builder,
            Root<Employee> root,
            Long organizationId,
            String searchPattern,
            EmploymentStatus status,
            String department,
            boolean unknownDepartment,
            LocalDate fromDate,
            LocalDate toDate) {

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(builder.equal(root.get("organization").get("id"), organizationId));

        if (status != null) {
            predicates.add(builder.equal(root.get("employmentStatus"), status));
        }

        if (searchPattern != null && !searchPattern.isBlank()) {
            predicates.add(builder.or(
                    builder.like(builder.lower(root.get("employeeCode")),
                            searchPattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("firstName")),
                            searchPattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("lastName")),
                            searchPattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("workEmail")),
                            searchPattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("department")),
                            searchPattern, LIKE_ESCAPE),
                    builder.like(builder.lower(root.get("designation")),
                            searchPattern, LIKE_ESCAPE)));
        }

        if (unknownDepartment) {
            Predicate nullDepartment = builder.isNull(root.get("department"));
            Predicate blankDepartment = builder.equal(
                    builder.trim(root.get("department")), "");
            predicates.add(builder.or(nullDepartment, blankDepartment));
        } else if (department != null && !department.isBlank()) {
            predicates.add(builder.equal(root.get("department"), department));
        }

        if (fromDate != null) {
            predicates.add(builder.greaterThanOrEqualTo(
                    root.get("joiningDate"), fromDate));
        }
        if (toDate != null) {
            predicates.add(builder.lessThanOrEqualTo(
                    root.get("joiningDate"), toDate));
        }

        return predicates.toArray(Predicate[]::new);
    }

    private void applySort(
            CriteriaBuilder builder,
            CriteriaQuery<Employee> query,
            Root<Employee> root,
            Pageable pageable) {

        List<Order> orders = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            String property = order.getProperty();
            if (!property.equals("id") && !property.equals("joiningDate")) {
                continue;
            }
            orders.add(order.isAscending()
                    ? builder.asc(root.get(property))
                    : builder.desc(root.get(property)));
        }
        if (orders.isEmpty()) {
            orders.add(builder.asc(root.get("id")));
        }
        query.orderBy(orders);
    }
}
