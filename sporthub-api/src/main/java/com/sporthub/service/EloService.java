package com.sporthub.service;

import org.springframework.stereotype.Service;

@Service
public class EloService {
    public int delta(double ownAverage, double opponentAverage, boolean won) {
        return EloPolicy.calculate(ownAverage, opponentAverage,
            won ? EloPolicy.Outcome.TEAM_A_WIN : EloPolicy.Outcome.TEAM_B_WIN).deltaA();
    }

    public String tier(int points) {
        return EloPolicy.tier(points);
    }
}
