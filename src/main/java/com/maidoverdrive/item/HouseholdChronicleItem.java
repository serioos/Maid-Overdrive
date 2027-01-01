package com.maidoverdrive.item;

import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.network.OpenChroniclePacket;
import com.maidoverdrive.network.OverdriveNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Craftable Household Chronicle (Maid Scrapbook) item: opens a read-only scrapbook of
 * funniest master deaths, lifetime household stats, max-favorability milestones, and Obsessed encounters.
 */
public class HouseholdChronicleItem extends Item {
    public HouseholdChronicleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            HouseholdSavedData data = HouseholdSavedData.get(sl);
            List<String> lines = new ArrayList<>();
            List<HouseholdSavedData.ChronicleEntry> entries = data.getChronicle();
            for (int i = entries.size() - 1; i >= 0; i--) {
                HouseholdSavedData.ChronicleEntry e = entries.get(i);
                lines.add("[" + e.category().toUpperCase() + "] " + e.text());
            }
            long[] stats = new long[]{
                    data.getLogsFelled(), data.getOresMined(), data.getBlocksRepaired(),
                    data.getItemsSorted(), data.getTrashCleaned(), data.getTradesCompleted()
            };
            OverdriveNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                    new OpenChroniclePacket(lines, stats));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.maidoverdrive.household_chronicle.tooltip").withStyle(ChatFormatting.GRAY));
    }
}
