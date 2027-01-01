package com.maidoverdrive.extension;

import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.LittleMaidExtension;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.ExtraMaidBrainManager;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.task.*;

@LittleMaidExtension
public class OverdriveLittleMaidExtension implements ILittleMaid {

    @Override
    public void addMaidTask(TaskManager manager) {
        manager.add(new TaskLumberjack());
        manager.add(new TaskMiner());
        manager.add(new TaskShoveler());
        manager.add(new TaskChef());
        manager.add(new TaskGardener());
        manager.add(new TaskComposter());
        // Maid Overdrive 1.x tasks
        manager.add(new TaskLighter());
        manager.add(new TaskStripMiner());
        manager.add(new TaskRancher());
        manager.add(new TaskSorter());
        manager.add(new TaskCrafter());
        manager.add(new TaskTrader());
        // Maid Overdrive 2.0 tasks
        manager.add(new TaskCleaner());
        manager.add(new TaskMerchant());
        manager.add(new TaskSteward());
    }

    @Override
    public void registerTaskData(TaskDataRegister register) {
        OverdriveTaskDataKeys.registerAll(register);
    }

    @Override
    public void addExtraMaidBrain(ExtraMaidBrainManager manager) {
        manager.addExtraMaidBrain(new OverdriveMaidBrain());
    }
}
