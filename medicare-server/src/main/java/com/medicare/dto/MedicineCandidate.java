package com.medicare.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MedicineCandidate {
    private Long id;
    private String name;
    private String spec;
    private String unit;
    private Integer stock;
}
