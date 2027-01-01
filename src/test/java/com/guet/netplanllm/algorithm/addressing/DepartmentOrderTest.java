package com.guet.netplanllm.algorithm.addressing;

import com.guet.netplanllm.algorithm.requirement.Department;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DepartmentOrderTest {

    private static Department dept(String name, int hosts) {
        return new Department(name, hosts, false);
    }

    @Test
    void sortsByHostCountDescending() {
        List<Department> sorted = DepartmentOrder.sorted(
                List.of(dept("A", 10), dept("B", 300), dept("C", 60)));

        assertEquals(List.of("B", "C", "A"), sorted.stream().map(Department::name).toList());
    }

    @Test
    void breaksTieByNameAscending() {
        List<Department> sorted = DepartmentOrder.sorted(
                List.of(dept("B", 50), dept("A", 50), dept("C", 50)));

        assertEquals(List.of("A", "B", "C"), sorted.stream().map(Department::name).toList());
    }

    @Test
    void doesNotMutateInputList() {
        List<Department> input = new ArrayList<>(List.of(dept("A", 10), dept("B", 300)));
        DepartmentOrder.sorted(input);

        assertEquals(List.of("A", "B"), input.stream().map(Department::name).toList());
    }

    @Test
    void isTotalOrderWithoutTies() {
        List<Department> sorted = DepartmentOrder.sorted(
                List.of(dept("B", 10), dept("A", 10), dept("C", 10), dept("D", 300)));

        assertEquals(List.of("D", "A", "B", "C"), sorted.stream().map(Department::name).toList());
    }
}