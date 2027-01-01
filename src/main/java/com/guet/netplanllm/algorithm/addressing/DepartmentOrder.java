package com.guet.netplanllm.algorithm.addressing;

import com.guet.netplanllm.algorithm.requirement.Department;

import java.util.Comparator;
import java.util.List;

public final class DepartmentOrder {

    public static final Comparator<Department> CANONICAL =
            Comparator.comparingInt(Department::hostCount).reversed()
                    .thenComparing(Department::name);

    private DepartmentOrder() {
    }

    public static List<Department> sorted(List<Department> departments) {
        return departments.stream().sorted(CANONICAL).toList();
    }
}