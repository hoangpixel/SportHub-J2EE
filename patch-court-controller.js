const fs = require('fs');
let c = fs.readFileSync('sporthub-api/src/main/java/com/sporthub/controller/OwnerCourtController.java', 'utf8');

const newMethod = `
    @DeleteMapping("/courts/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
    public ResponseEntity<Void> deleteCourt(@PathVariable Long id) {
        courtService.deleteCourt(authHelper.getCurrentUserId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/courts/{id}/schedule")`;

c = c.replace('    @GetMapping("/courts/{id}/schedule")', newMethod);
fs.writeFileSync('sporthub-api/src/main/java/com/sporthub/controller/OwnerCourtController.java', c);
