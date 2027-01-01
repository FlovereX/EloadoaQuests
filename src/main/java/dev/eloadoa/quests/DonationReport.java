package dev.eloadoa.quests;

import java.util.UUID;

/** One donation the Foreman script has already accepted: who gave how much, and the ID of that donation. */
record DonationReport(UUID player,int amount,UUID id){
    /** /donate takes one held stack, and Minecraft allows no stack above 99. */
    static final int MAX=99;
    /** Accepts exactly {@code <player uuid> <amount> <donation uuid>} and nothing that merely resembles it. */
    static DonationReport parse(String[] args){
        if(args.length!=3)throw new IllegalArgumentException("expected player, amount and donation ID");
        if(!args[1].matches("[1-9][0-9]?"))throw new IllegalArgumentException("amount must be a whole number from 1 to "+MAX);
        return new DonationReport(uuid(args[0]),Integer.parseInt(args[1]),uuid(args[2]));
    }
    private static UUID uuid(String text){
        UUID id=UUID.fromString(text);
        if(!id.toString().equalsIgnoreCase(text))throw new IllegalArgumentException("incomplete UUID");
        return id;
    }
}
