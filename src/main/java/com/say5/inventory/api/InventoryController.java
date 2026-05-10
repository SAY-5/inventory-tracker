package com.say5.inventory.api;

import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.model.InventoryRecord;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/sku")
public class InventoryController {

    private final InventoryService service;
    private final InventoryProperties props;

    public InventoryController(InventoryService service, InventoryProperties props) {
        this.service = service;
        this.props = props;
    }

    @GetMapping("/{sku}")
    public ResponseEntity<InventoryDto> get(
            @PathVariable String sku, @RequestParam(required = false) String warehouseNode) {
        String node = (warehouseNode == null || warehouseNode.isBlank()) ? props.getNodeId() : warehouseNode;
        InventoryRecord rec = service.get(sku, node);
        return ResponseEntity.ok(InventoryDto.from(rec));
    }

    @PutMapping("/{sku}")
    public ResponseEntity<InventoryDto> put(@PathVariable String sku, @Valid @RequestBody PutRequest body) {
        String node =
                body.warehouseNode == null || body.warehouseNode.isBlank() ? props.getNodeId() : body.warehouseNode;
        InventoryRecord rec = service.put(sku, node, body.available);
        return ResponseEntity.ok(InventoryDto.from(rec));
    }

    @PostMapping("/{sku}/reserve")
    public ResponseEntity<InventoryDto> reserve(@PathVariable String sku, @Valid @RequestBody MutationRequest body) {
        String node =
                body.warehouseNode == null || body.warehouseNode.isBlank() ? props.getNodeId() : body.warehouseNode;
        InventoryRecord rec = service.reserve(sku, node, body.qty, body.requestId);
        return ResponseEntity.ok(InventoryDto.from(rec));
    }

    @PostMapping("/{sku}/release")
    public ResponseEntity<InventoryDto> release(@PathVariable String sku, @Valid @RequestBody MutationRequest body) {
        String node =
                body.warehouseNode == null || body.warehouseNode.isBlank() ? props.getNodeId() : body.warehouseNode;
        InventoryRecord rec = service.release(sku, node, body.qty, body.requestId);
        return ResponseEntity.ok(InventoryDto.from(rec));
    }

    public static class MutationRequest {
        @Min(1)
        public long qty;

        public String warehouseNode;

        @NotBlank
        public String requestId;
    }

    public static class PutRequest {
        @Min(0)
        public long available;

        public String warehouseNode;
    }
}
