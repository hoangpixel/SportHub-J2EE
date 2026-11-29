package com.sporthub.service;

import com.sporthub.entity.Tournament;
import com.sporthub.exception.ResourceNotFoundException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Authenticated V1 metadata reads only. No registration inventory, roster certification or Rank creation. */
@Service
@Transactional(readOnly=true)
public class TournamentDiscoveryService {
    @PersistenceContext private EntityManager em;
    public record View(String id,String name,String sportId,String sportName,String status,boolean ranked,
        LocalDate registrationStart,LocalDate registrationEnd,LocalDate startDate,LocalDate endDate,
        Integer maxTeams,long registeredTeams,String venueName,boolean registrationAvailable) {}
    public record Listing(List<View> content,int number,long totalElements,int totalPages){public Listing{content=List.copyOf(content);}}
    public Listing list(long actor,String keyword,int page,int size){
        active(actor);
        if(keyword==null||keyword.length()>200||page<0||size<1||size>50||page>Integer.MAX_VALUE/size)throw new IllegalArgumentException("INVALID_TOURNAMENT_PAGE");
        String text=keyword.strip().toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_");
        String where=" WHERE (:keyword='' OR lower(t.name) LIKE :keyword ESCAPE '!')";
        String filter=text.isEmpty()?"":"%"+text+"%";
        long total=em.createQuery("SELECT COUNT(t) FROM Tournament t"+where,Long.class).setParameter("keyword",filter).getSingleResult();
        var rows=em.createQuery("SELECT t FROM Tournament t JOIN FETCH t.sport LEFT JOIN FETCH t.venue"+where+" ORDER BY t.id DESC",Tournament.class)
            .setParameter("keyword",filter).setFirstResult(page*size).setMaxResults(size).getResultList();
        // One grouped query per page, rather than one registration COUNT query per card.
        Map<Long,Long> counts=new HashMap<>();
        if(!rows.isEmpty())for(Object[] r:em.createQuery("SELECT e.tournament.id,COUNT(e) FROM TournamentTeam e WHERE e.tournament.id IN :ids GROUP BY e.tournament.id",Object[].class)
                .setParameter("ids",rows.stream().map(Tournament::getId).toList()).getResultList())counts.put((Long)r[0],(Long)r[1]);
        long pages=total/size+(total%size==0?0:1);if(pages>Integer.MAX_VALUE)throw new IllegalStateException("TOURNAMENT_PAGE_LIMIT");
        return new Listing(rows.stream().map(t->view(t,counts.getOrDefault(t.getId(),0L))).toList(),page,total,(int)pages);
    }
    public View detail(long actor,long id){
        active(actor);if(id<=0)throw new IllegalArgumentException("INVALID_TOURNAMENT_ID");
        var rows=em.createQuery("SELECT t FROM Tournament t JOIN FETCH t.sport LEFT JOIN FETCH t.venue WHERE t.id=:id",Tournament.class).setParameter("id",id).getResultList();
        if(rows.isEmpty())throw new ResourceNotFoundException("Tournament not found");
        long count=em.createQuery("SELECT COUNT(e) FROM TournamentTeam e WHERE e.tournament.id=:id",Long.class).setParameter("id",id).getSingleResult();
        return view(rows.getFirst(),count);
    }
    private void active(long actor){if(actor<=0)throw new SecurityException("ACTIVE_ACTOR_REQUIRED");var user=em.find(com.sporthub.entity.User.class,actor);if(user==null||user.getStatus()!=com.sporthub.enums.UserStatus.ACTIVE)throw new SecurityException("ACTIVE_ACTOR_REQUIRED");}
    private View view(Tournament t,long count){return new View(t.getId().toString(),t.getName(),t.getSport().getId().toString(),t.getSport().getName(),t.getStatus(),Boolean.TRUE.equals(t.getRanked()),t.getRegistrationStart(),t.getRegistrationEnd(),t.getStartDate(),t.getEndDate(),t.getMaxTeams(),count,t.getVenue()==null?null:t.getVenue().getName(),false);}
}
