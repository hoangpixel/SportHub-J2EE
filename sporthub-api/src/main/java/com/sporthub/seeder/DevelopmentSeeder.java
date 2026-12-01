package com.sporthub.seeder;
import com.sporthub.entity.Sport;
import com.sporthub.repository.SportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
@Component
@RequiredArgsConstructor
public class DevelopmentSeeder {
    private final SportRepository sportRepository;
    public void seed() { seedSports(); }
        private void seedSports() {

        seedSport(
                "Football",
                "Môn bóng đá",
                "/images/sports/football.png",
                90
        );

        seedSport(
                "Badminton",
                "Môn cầu lông",
                "/images/sports/badminton.png",
                60
        );

        seedSport(
                "Tennis",
                "Môn quần vợt",
                "/images/sports/tennis.png",
                60
        );

        seedSport(
                "Basketball",
                "Môn bóng rổ",
                "/images/sports/basketball.png",
                90
        );

        seedSport(
                "Volleyball",
                "Môn bóng chuyền",
                "/images/sports/volleyball.png",
                90
        );

        seedSport(
                "Pickleball",
                "Môn Pickleball",
                "/images/sports/pickleball.png",
                15
        );
        }

        private void seedSport(
                String name,
                String description,
                String iconUrl,
                Integer defaultMatchDurationMinutes) {

        var existing = sportRepository.findByNameIgnoreCase(name);
        if (existing.isPresent()) {
                if (existing.get().getId() == null || existing.get().getId() <= 0)
                        throw new IllegalStateException("Ambiguous development Sport identity");
                return;
        }

        Sport sport = new Sport();

        sport.setName(name);
        sport.setDescription(description);
        sport.setIconUrl(iconUrl);
        sport.setDefaultMatchDurationMinutes(defaultMatchDurationMinutes);

        sportRepository.save(sport);
        }
}
